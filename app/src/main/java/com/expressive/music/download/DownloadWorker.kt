package com.expressive.music.download

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.expressive.music.MusicApp
import com.expressive.music.data.db.DownloadEntity
import com.expressive.music.data.net.Http
import com.expressive.music.data.source.NewPipeBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException

/**
 * Скачивание трека в Music/Expressive через MediaStore:
 * на Android 10+ без разрешений, ниже — через публичную директорию.
 */
class DownloadWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext as? MusicApp ?: return@withContext Result.failure()
        val container = app.container
        val downloads = container.database.downloads()

        val trackId = inputData.getString(KEY_TRACK_ID)
        val url = inputData.getString(KEY_URL)
        if (trackId.isNullOrBlank() || url.isNullOrBlank()) return@withContext Result.failure()

        val title = inputData.getString(KEY_TITLE) ?: "Трек"
        val artist = inputData.getString(KEY_ARTIST) ?: ""
        val album = inputData.getString(KEY_ALBUM)
        val artwork = inputData.getString(KEY_ARTWORK)
        val lyricsKey = inputData.getString(KEY_LYRICS_KEY)

        downloads.updateStatus(trackId, DownloadEntity.STATUS_RUNNING, 0, null, System.currentTimeMillis())

        try {
            if (inputData.getBoolean(KEY_IS_LOCAL, false)) {
                downloads.updateResult(trackId, DownloadEntity.STATUS_DONE, null, System.currentTimeMillis())
                return@withContext Result.success()
            }

            val resolvedUrl = if (NewPipeBridge.isLazyUri(url)) {
                NewPipeBridge.resolvePlayableUrl(url) ?: throw IOException("Не удалось получить ссылку на аудиопоток")
            } else {
                url
            }

            val request = Request.Builder().url(resolvedUrl).build()
            val response = Http.client.newCall(request).execute()
            response.use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                val body = resp.body ?: throw IOException("Пустой ответ")
                val total = body.contentLength().takeIf { it > 0 } ?: 0L
                val mime = resp.header("Content-Type")?.substringBefore(';')?.trim()
                val extension = extensionFor(url, mime)

                val target = insertPending(title, artist, album, mime, extension)
                    ?: throw IOException("Не удалось создать файл в медиатеке")

                var written = 0L
                val source = body.source()
                val sink = applicationContext.contentResolver.openOutputStream(target, "w")
                    ?: throw IOException("Нет доступа на запись")
                sink.use { output ->
                    val buffer = okio.Buffer()
                    while (true) {
                        val read = source.read(buffer, 64 * 1024)
                        if (read == -1L) break
                        output.write(buffer.readByteArray())
                        written += read
                        if (total > 0) {
                            val progress = ((written * 100) / total).toInt().coerceIn(0, 100)
                            downloads.updateProgress(trackId, progress, System.currentTimeMillis())
                            setProgress(workDataOf(KEY_PROGRESS to progress, KEY_TOTAL to total))
                        }
                    }
                }
                markReady(target)

                downloads.updateResult(trackId, DownloadEntity.STATUS_DONE, target.toString(), System.currentTimeMillis())
                artwork?.let { url2 ->
                    lyricsKey?.let { key -> container.covers.save(key, url2) }
                }
            }
            Result.success()
        } catch (e: Exception) {
            downloads.updateStatus(
                trackId,
                DownloadEntity.STATUS_FAILED,
                0,
                e.message ?: e.javaClass.simpleName,
                System.currentTimeMillis(),
            )
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    // ----------------------------------------------------------- MediaStore

    private fun insertPending(title: String, artist: String, album: String?, mime: String?, extension: String): Uri? {
        val resolver = applicationContext.contentResolver
        val safeTitle = title.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "track" }
        val fileName = "$safeTitle.$extension"
        val mimeType = mime?.takeIf { it.startsWith("audio/") } ?: guessMime(extension)

        return if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/Expressive")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
                put(MediaStore.Audio.Media.TITLE, safeTitle)
                put(MediaStore.Audio.Media.ARTIST, artist.ifBlank { "Неизвестный исполнитель" })
                put(MediaStore.Audio.Media.ALBUM, album ?: "Expressive Music")
            }
            resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "Expressive",
            )
            if (!dir.exists() && !dir.mkdirs()) return null
            var file = File(dir, fileName)
            var index = 1
            while (file.exists()) file = File(dir, "$safeTitle ($index).$extension").also { index++ }
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DATA, file.absolutePath)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.TITLE, safeTitle)
                put(MediaStore.Audio.Media.ARTIST, artist.ifBlank { "Неизвестный исполнитель" })
                put(MediaStore.Audio.Media.ALBUM, album ?: "Expressive Music")
            }
            resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
        }
    }

    private fun markReady(uri: Uri) {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
            runCatching {
                applicationContext.contentResolver.update(uri, values, null, null)
            }
        }
    }

    private fun extensionFor(url: String, mime: String?): String {
        val fromUrl = url.substringBefore('?').substringAfterLast('.', "").lowercase()
        if (fromUrl.length in 2..4 && fromUrl.all { it.isLetterOrDigit() }) return fromUrl
        return when (mime) {
            "audio/mpeg" -> "mp3"
            "audio/mp4", "audio/aac" -> "m4a"
            "audio/ogg", "application/ogg" -> "ogg"
            "audio/flac" -> "flac"
            "audio/wav", "audio/x-wav" -> "wav"
            "audio/webm" -> "webm"
            else -> "mp3"
        }
    }

    private fun guessMime(extension: String): String = when (extension) {
        "mp3" -> "audio/mpeg"
        "m4a", "aac" -> "audio/mp4"
        "ogg", "oga", "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        else -> "audio/mpeg"
    }

    companion object {
        const val KEY_TRACK_ID = "track_id"
        const val KEY_URL = "url"
        const val KEY_TITLE = "title"
        const val KEY_ARTIST = "artist"
        const val KEY_ALBUM = "album"
        const val KEY_ARTWORK = "artwork"
        const val KEY_LYRICS_KEY = "lyrics_key"
        const val KEY_IS_LOCAL = "is_local"
        const val KEY_PROGRESS = "progress"
        const val KEY_TOTAL = "total"
    }
}
