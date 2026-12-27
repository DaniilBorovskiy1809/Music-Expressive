package com.expressive.music.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import com.expressive.music.data.net.Http
import com.expressive.music.data.source.EclipsePluginManager
import com.expressive.music.data.source.LocalAudioInspector
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.ListeningExecutorService
import com.google.common.util.concurrent.MoreExecutors
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Загрузчик обложек для MediaSession, уведомления и экрана блокировки.
 *
 * Штатный DataSourceBitmapLoader из Media3 не умеет:
 *  - `localart://` (встроенные обложки локальных FLAC/MP3/OGG/SAF-файлов);
 *  - заголовки защищённых Eclipse-плагинов;
 *  - fallback для MediaStore albumart на Android 10+.
 * Кроме того, обложка уменьшается до безопасного размера, чтобы не упереться
 * в TransactionTooLargeException при передаче bitmap в системные медиа-контролы.
 */
@OptIn(UnstableApi::class)
class ArtworkBitmapLoader(private val context: Context) : BitmapLoader {

    private val executor: ListeningExecutorService = MoreExecutors.listeningDecorator(
        Executors.newFixedThreadPool(2) { runnable ->
            Thread(runnable, "artwork-bitmap-loader").apply { isDaemon = true }
        },
    )

    private val httpClient = Http.client.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    private val cache = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.byteCount / 1024).coerceAtLeast(1)
    }

    override fun supportsMimeType(mimeType: String): Boolean =
        mimeType.startsWith("image/", ignoreCase = true)

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> =
        executor.submit(Callable { decodeScaled(data) })

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        val key = uri.toString()
        val cached = synchronized(cache) { cache.get(key) }
        if (cached != null) return Futures.immediateFuture(cached)
        return executor.submit(Callable {
            val bytes = readBytes(uri) ?: throw IOException("Не удалось загрузить обложку: $key")
            val bitmap = decodeScaled(bytes)
            synchronized(cache) { cache.put(key, bitmap) }
            bitmap
        })
    }

    private fun readBytes(uri: Uri): ByteArray? {
        val value = uri.toString()
        if (LocalAudioInspector.isLocalArtUri(value)) {
            val (audioUri, albumId) = LocalAudioInspector.parseLocalArtUri(uri)
            val file = LocalAudioInspector.getOrExtractCoverFile(context, audioUri, albumId)
            return file?.let { runCatching { it.readBytes() }.getOrNull() }
        }

        when (uri.scheme?.lowercase()) {
            "file" -> {
                val path = uri.path ?: return null
                return runCatching { File(path).readBytes() }.getOrNull()
            }

            "content" -> {
                val direct = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { readAtMost(it) }
                }.getOrNull()?.takeIf { it.isNotEmpty() }
                if (direct != null) return direct

                // MediaStore albumart на Android 10+ часто пуст для FLAC/OGG —
                // достаём встроенную обложку через тот же механизм, что и Coil.
                val (audioUri, albumId) = LocalAudioInspector.resolveAudioUriForAlbumArt(context, uri)
                val file = LocalAudioInspector.getOrExtractCoverFile(context, audioUri, albumId)
                return file?.let { runCatching { it.readBytes() }.getOrNull() }
            }
        }

        if (Http.isHttpUrl(value)) {
            val headers = EclipsePluginManager.cachedImageHeaders(value)
            val request = Request.Builder()
                .url(value)
                .header("User-Agent", Http.BROWSER_USER_AGENT)
                .header("Accept", "image/*,*/*;q=0.8")
                .apply { headers.forEach { (name, headerValue) -> header(name, headerValue) } }
                .build()
            return runCatching {
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    response.body?.byteStream()?.use { readAtMost(it) }
                }
            }.getOrNull()?.takeIf { it.isNotEmpty() }
        }

        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { readAtMost(it) }
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    private fun readAtMost(stream: InputStream): ByteArray {
        val out = ByteArrayOutputStream(32 * 1024)
        val buffer = ByteArray(16 * 1024)
        var total = 0
        val limit = MAX_ARTWORK_BYTES
        while (total < limit) {
            val read = stream.read(buffer, 0, minOf(buffer.size, limit - total))
            if (read <= 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    private fun decodeScaled(bytes: ByteArray): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > MAX_DIMENSION * 2 ||
            bounds.outHeight / sample > MAX_DIMENSION * 2
        ) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw IOException("Не удалось декодировать обложку")
        val maxSide = maxOf(decoded.width, decoded.height)
        if (maxSide <= MAX_DIMENSION) return decoded
        val scale = MAX_DIMENSION.toFloat() / maxSide.toFloat()
        val targetWidth = (decoded.width * scale).toInt().coerceAtLeast(1)
        val targetHeight = (decoded.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(decoded, targetWidth, targetHeight, true)
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    companion object {
        private const val MAX_DIMENSION = 512
        private const val MAX_ARTWORK_BYTES = 12 * 1024 * 1024
    }
}
