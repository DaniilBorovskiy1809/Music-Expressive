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
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Потоковое чтение Deezer BF_CBC_STRIPE с произвольным доступом.
 * Первые 2048 байт каждой 6144-байтной полосы зашифрованы,
 * остальные 4096 байт идут открытым текстом.
 */
@OptIn(UnstableApi::class)
class DeezerDataSource(
    private val client: OkHttpClient = Http.downloadClient,
) : BaseDataSource(true) {

    private var uri: Uri? = null
    private var call: okhttp3.Call? = null
    private var response: okhttp3.Response? = null
    private var input: InputStream? = null
    private var position = 0L
    private var bytesRemaining = C.LENGTH_UNSET.toLong()
    private var key: ByteArray? = null
    private var stripe = ByteArray(0)
    private var stripeOffset = 0
    private var stripeValid = 0
    private var firstStripe = true
    private var leadingSkip = 0
    private var contentStart = 0L
    private var started = false

    override fun open(dataSpec: DataSpec): Long {
        close()
        val fragment = dataSpec.uri.fragment.orEmpty()
        val trackId = fragment.substringAfter("deezer=", "").ifBlank { null }
            ?: throw IOException("Deezer stream is missing its track id")
        uri = dataSpec.uri
        position = dataSpec.position
        contentStart = dataSpec.position / STRIPE * STRIPE
        leadingSkip = (dataSpec.position - contentStart).toInt()
        key = blowfishKey(trackId)
        firstStripe = true
        stripe = ByteArray(0)
        stripeOffset = 0
        stripeValid = 0
        val request = Request.Builder()
            .url(dataSpec.uri.toString().substringBefore('#'))
            .header("User-Agent", USER_AGENT)
            .header("Range", "bytes=$contentStart-")
            .apply {
                dataSpec.httpRequestHeaders.forEach { (name, value) ->
                    if (!name.equals("Range", true)) header(name, value)
                }
            }
            .build()
        call = client.newCall(request)
        response = call?.execute()
        val active = response ?: throw IOException("Deezer request failed")
        if (!active.isSuccessful) {
            active.close()
            throw IOException("Deezer stream answered HTTP ${active.code}")
        }
        if (contentStart > 0 && active.code != 206) {
            active.close()
            throw IOException("Deezer did not honour the byte-range request")
        }
        input = active.body?.byteStream() ?: throw IOException("Deezer returned no body")
        val responseLength = active.body?.contentLength() ?: -1
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            dataSpec.length
        } else if (responseLength >= 0) {
            (responseLength - leadingSkip).coerceAtLeast(0)
        } else {
            C.LENGTH_UNSET.toLong()
        }
        transferStarted(dataSpec)
        started = true
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val activeInput = input ?: throw IOException("Deezer data source is not open")
        while (true) {
            if (stripeOffset >= stripeValid) {
                if (!fillStripe(activeInput)) return C.RESULT_END_OF_INPUT
            }
            if (stripeOffset < stripeValid) break
        }
        var count = minOf(length, stripeValid - stripeOffset)
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) {
            count = minOf(count, bytesRemaining.toInt())
        }
        if (count <= 0) return C.RESULT_END_OF_INPUT
        System.arraycopy(stripe, stripeOffset, buffer, offset, count)
        stripeOffset += count
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) bytesRemaining -= count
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
        key = null
        stripe = ByteArray(0)
        stripeOffset = 0
        stripeValid = 0
        if (started) {
            started = false
            transferEnded()
        }
    }

    private fun fillStripe(activeInput: InputStream): Boolean {
        var total = 0
        val raw = ByteArray(STRIPE)
        while (total < raw.size) {
            val count = activeInput.read(raw, total, raw.size - total)
            if (count < 0) break
            total += count
        }
        if (total <= 0) return false
        val isFirst = firstStripe
        val current = raw.copyOf(total)
        val output = if (firstStripe || total >= ENCRYPTED_PART) {
            val decrypted = decryptFirstChunk(current, key ?: return false)
            decrypted + current.copyOfRange(
                minOf(ENCRYPTED_PART, current.size),
                current.size,
            )
        } else {
            current
        }
        firstStripe = false
        val depadded = if (
            isFirst &&
            position == 0L &&
            output.size >= 8 &&
            output[0].toInt() == 0 &&
            String(output, 4, 4, Charsets.US_ASCII) != "ftyp"
        ) {
            var start = 0
            while (start < output.size && output[start].toInt() == 0) start++
            output.copyOfRange(start, output.size)
        } else {
            output
        }
        stripe = depadded
        stripeOffset = leadingSkip.coerceIn(0, depadded.size)
        stripeValid = depadded.size
        leadingSkip = 0
        return true
    }

    companion object {
        private const val STRIPE = 2048 * 3
        private const val ENCRYPTED_PART = 2048
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        fun isEncrypted(uri: Uri): Boolean =
            uri.fragment?.startsWith("deezer=") == true

        fun blowfishKey(trackId: String): ByteArray {
            val md5 = MessageDigest.getInstance("MD5")
                .digest(trackId.toByteArray(Charsets.US_ASCII))
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val secret = "g4el58wc0zvf9na1"
            return ByteArray(16) { index ->
                (md5[index].code xor md5[index + 16].code xor secret[index].code).toByte()
            }
        }

        private fun decryptFirstChunk(chunk: ByteArray, key: ByteArray): ByteArray {
            val size = minOf(ENCRYPTED_PART, chunk.size)
            if (size < ENCRYPTED_PART) return chunk.copyOf()
            val cipher = Cipher.getInstance("Blowfish/CBC/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(key, "Blowfish"),
                IvParameterSpec(byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7)),
            )
            return cipher.doFinal(chunk, 0, ENCRYPTED_PART)
        }
    }
}
