package com.expressive.music.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import com.expressive.music.data.net.Http
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.min

/**
 * Потоковое чтение Yandex Music transport=encraw с произвольным доступом.
 * AES-128-CTR, нулевой начальный счётчик, ключ в hex передаётся во фрагменте
 * ссылки `#yandex_key=...`. Смещение внутри 16-байтного блока учитывается
 * через пропуск соответствующего количества байт keystream.
 */
@OptIn(UnstableApi::class)
class YandexDataSource(
    private val client: OkHttpClient = Http.downloadClient,
) : BaseDataSource(true) {

    private var uri: Uri? = null
    private var call: okhttp3.Call? = null
    private var response: okhttp3.Response? = null
    private var input: InputStream? = null
    private var cipher: Cipher? = null
    private var remaining = C.LENGTH_UNSET.toLong()
    private var scratch = ByteArray(0)
    private var plain = ByteArray(0)
    private var plainOffset = 0
    private var plainValid = 0
    private var started = false

    override fun open(dataSpec: DataSpec): Long {
        close()
        val keyHex = dataSpec.uri.fragment
            .orEmpty()
            .substringAfter("yandex_key=", "")
            .substringBefore('&')
            .trim()
        if (keyHex.isBlank()) throw IOException("Yandex stream is missing its decryption key")
        val key = decodeKey(keyHex)
        val position = dataSpec.position.coerceAtLeast(0L)
        uri = dataSpec.uri

        val request = Request.Builder()
            .url(dataSpec.uri.toString().substringBefore('#'))
            .header("User-Agent", Http.BROWSER_USER_AGENT)
            .header("Range", "bytes=$position-")
            .apply {
                dataSpec.httpRequestHeaders.forEach { (name, value) ->
                    if (!name.equals("Range", ignoreCase = true)) header(name, value)
                }
            }
            .build()
        call = client.newCall(request)
        response = call?.execute()
        val active = response ?: throw IOException("Yandex request failed")
        if (!active.isSuccessful) {
            active.close()
            throw IOException("Yandex stream answered HTTP ${active.code}")
        }
        if (position > 0 && active.code != 206) {
            active.close()
            throw IOException("Yandex did not honour the byte-range request")
        }
        input = active.body?.byteStream() ?: throw IOException("Yandex returned no body")

        val responseLength = active.body?.contentLength() ?: -1L
        remaining = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            responseLength >= 0 -> responseLength
            else -> C.LENGTH_UNSET.toLong()
        }

        val blockNumber = position / AES_BLOCK_SIZE
        val blockOffset = (position % AES_BLOCK_SIZE).toInt()
        val counter = ByteArray(AES_BLOCK_SIZE)
        var value = blockNumber
        for (index in AES_BLOCK_SIZE - 1 downTo 0) {
            counter[index] = (value and 0xFF).toByte()
            value = value ushr 8
        }
        val activeCipher = Cipher.getInstance("AES/CTR/NoPadding")
        activeCipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(key, "AES"),
            IvParameterSpec(counter),
        )
        if (blockOffset > 0) activeCipher.update(ByteArray(blockOffset))
        cipher = activeCipher

        plain = ByteArray(0)
        plainOffset = 0
        plainValid = 0
        transferStarted(dataSpec)
        started = true
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val activeInput = input ?: throw IOException("Yandex data source is not open")
        val activeCipher = cipher ?: throw IOException("Yandex data source is not open")

        while (plainOffset >= plainValid) {
            if (remaining != C.LENGTH_UNSET.toLong() && remaining <= 0L) {
                return C.RESULT_END_OF_INPUT
            }
            val maxRead = if (remaining != C.LENGTH_UNSET.toLong()) {
                min(SCRATCH_SIZE.toLong(), remaining).toInt()
            } else {
                SCRATCH_SIZE
            }
            if (maxRead <= 0) return C.RESULT_END_OF_INPUT
            if (scratch.size < maxRead) scratch = ByteArray(maxRead)
            val read = activeInput.read(scratch, 0, maxRead)
            if (read < 0) return C.RESULT_END_OF_INPUT
            if (read == 0) continue
            val decrypted = activeCipher.update(scratch, 0, read) ?: continue
            if (decrypted.isEmpty()) continue
            if (plain.size < decrypted.size) plain = ByteArray(decrypted.size)
            System.arraycopy(decrypted, 0, plain, 0, decrypted.size)
            plainOffset = 0
            plainValid = decrypted.size
        }

        var count = min(length, plainValid - plainOffset)
        if (remaining != C.LENGTH_UNSET.toLong()) {
            count = min(count.toLong(), remaining).toInt()
        }
        if (count <= 0) return C.RESULT_END_OF_INPUT
        System.arraycopy(plain, plainOffset, buffer, offset, count)
        plainOffset += count
        if (remaining != C.LENGTH_UNSET.toLong()) remaining -= count
        bytesTransferred(count)
        return count
    }

    override fun getUri(): Uri? = uri

    override fun getResponseHeaders(): Map<String, List<String>> =
        response?.headers?.toMultimap() ?: emptyMap()

    override fun close() {
        try {
            input?.close()
        } catch (_: IOException) {
        } finally {
            input = null
        }
        response?.close()
        response = null
        call?.cancel()
        call = null
        uri = null
        cipher = null
        remaining = C.LENGTH_UNSET.toLong()
        scratch = ByteArray(0)
        plain = ByteArray(0)
        plainOffset = 0
        plainValid = 0
        if (started) {
            started = false
            transferEnded()
        }
    }

    companion object {
        private const val AES_BLOCK_SIZE = 16
        private const val SCRATCH_SIZE = 64 * 1024

        fun isEncrypted(uri: Uri): Boolean =
            uri.fragment?.startsWith("yandex_key=") == true

        private fun decodeKey(value: String): ByteArray {
            if (value.length != AES_BLOCK_SIZE * 2) {
                throw IOException("Invalid Yandex AES key length")
            }
            return ByteArray(AES_BLOCK_SIZE) { index ->
                val high = Character.digit(value[index * 2], 16)
                val low = Character.digit(value[index * 2 + 1], 16)
                if (high < 0 || low < 0) throw IOException("Invalid Yandex AES key")
                ((high shl 4) or low).toByte()
            }
        }
    }
}
