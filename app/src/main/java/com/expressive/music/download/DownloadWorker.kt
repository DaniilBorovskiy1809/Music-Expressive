package com.expressive.music.download

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.expressive.music.MusicApp
import com.expressive.music.data.db.DownloadEntity
import com.expressive.music.data.db.SavedTrackEntity
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import com.expressive.music.data.source.DownloadKind
import com.expressive.music.data.source.DownloadOption
import com.expressive.music.data.source.EclipsePluginManager
import com.expressive.music.data.source.NewPipeBridge
import com.expressive.music.data.source.SourceRegistry
import com.expressive.music.data.source.StreamQuality
import com.expressive.music.data.source.YandexMusicSource
import com.expressive.music.playback.DeezerDataSource
import com.expressive.music.playback.YandexDataSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * Скачивание трека в Music/Expressive через MediaStore (с резервным сохранением в память приложения).
 * Использует Http.downloadClient (браузерный User-Agent, без 90-секундного callTimeout)
 * и автоматическое обновление устаревших lazy-ссылок YouTube/Tidal/SoundCloud при 403/410.
 */
@OptIn(UnstableApi::class)
class DownloadWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    @Volatile
    private var activeCall: Call? = null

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
        val albumKey = inputData.getString(KEY_ALBUM_KEY)
        val artwork = inputData.getString(KEY_ARTWORK)
        val lyricsKey = inputData.getString(KEY_LYRICS_KEY)
        val durationMs = inputData.getLong(KEY_DURATION_MS, -1L).takeIf { it > 0L }
        val trackNumber = inputData.getInt(KEY_TRACK_NUMBER, -1).takeIf { it > 0 }
        val year = inputData.getString(KEY_YEAR)
        val sourceId = inputData.getString(KEY_SOURCE_ID) ?: "downloads"
        val sourceName = inputData.getString(KEY_SOURCE_NAME) ?: "Загрузки"
        val artistId = inputData.getString(KEY_ARTIST_ID)
        val downloadQuality = StreamQuality.fromId(inputData.getString(KEY_QUALITY))
        val optionKind = runCatching {
            DownloadKind.valueOf(inputData.getString(KEY_OPTION_KIND).orEmpty())
        }.getOrDefault(DownloadKind.AUDIO)
        val optionId = inputData.getString(KEY_OPTION_ID)
        val optionCodec = inputData.getString(KEY_OPTION_CODEC)
        val optionBitrate = inputData.getInt(KEY_OPTION_BITRATE, -1).takeIf { it > 0 }
        val optionHeight = inputData.getInt(KEY_OPTION_HEIGHT, -1).takeIf { it > 0 }
        val selectedOption = optionId?.takeIf { it.isNotBlank() }?.let { id ->
            DownloadOption(
                id = id,
                kind = optionKind,
                label = "",
                hint = "",
                codec = optionCodec,
                bitrateKbps = optionBitrate,
                height = optionHeight,
            )
        }
        // Если пользователь выбрал аудио для видеоклипа, файл должен лечь
        // в Music, а не в Movies. Флаг трека используется только как резерв,
        // когда источник не прислал ни одного варианта.
        val isVideo = selectedOption?.isVideo
            ?: inputData.getBoolean(KEY_IS_VIDEO, false)
        val downloadFolder = container.preferences.downloadFolderOnce()
            .trim()
            .ifBlank { "Expressive" }

        downloads.updateStatus(trackId, DownloadEntity.STATUS_RUNNING, 0, null, System.currentTimeMillis())
        var target: Uri? = null
        val callWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                activeCall?.cancel()
            }
        }

        try {
            if (inputData.getBoolean(KEY_IS_LOCAL, false)) {
                downloads.updateResult(trackId, DownloadEntity.STATUS_DONE, url, System.currentTimeMillis())
                return@withContext Result.success()
            }

            var resolvedUrl = resolveUrl(
                url = url,
                forceRefresh = false,
                quality = downloadQuality,
                option = selectedOption,
                sourceId = sourceId,
                sourceName = sourceName,
                isVideo = isVideo,
                trackId = trackId,
                title = title,
                artist = artist,
                registry = container.registry,
            )

            // Deezer (BF_CBC_STRIPE) и Яндекс encraw (AES-128-CTR) отдают
            // зашифрованный поток. Скачиваем через тот же расшифровывающий
            // DataSource, что и плеер, иначе файл будет битым.
            val isYandexEncrypted = resolvedUrl.contains(YandexMusicSource.ENCRYPTED_FRAGMENT)
            if (resolvedUrl.contains("#deezer=") || isYandexEncrypted) {
                val source = if (isYandexEncrypted) {
                    YandexDataSource(Http.downloadClient)
                } else {
                    DeezerDataSource(Http.downloadClient)
                }
                try {
                    val spec = DataSpec.Builder()
                        .setUri(Uri.parse(resolvedUrl))
                        .setLength(C.LENGTH_UNSET.toLong())
                        .build()
                    val declaredLength = source.open(spec)
                    val total = declaredLength.takeIf { it > 0 } ?: 0L
                    val mime = source.responseHeaders["Content-Type"]
                        ?.firstOrNull()
                        ?.substringBefore(';')
                        ?.trim()
                        ?.lowercase()
                    val extension = extensionFor(resolvedUrl, mime ?: "audio/mpeg", isVideo = false)
                    target = createTargetUri(
                        title, artist, album, mime, extension, downloadFolder, isVideo = false,
                    )
                        ?: throw IOException("Не удалось создать файл для сохранения")
                    val outputTarget = target ?: throw IOException("Не удалось создать файл для сохранения")

                    var written = 0L
                    var lastReportedProgress = -1
                    var lastReportTime = 0L
                    val sink = openOutput(outputTarget)
                        ?: throw IOException("Нет доступа на запись файла")
                    sink.use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (isStopped || !isActive) {
                                throw CancellationException("Загрузка отменена")
                            }
                            val read = source.read(buffer, 0, buffer.size)
                            if (read == C.RESULT_END_OF_INPUT) break
                            if (read <= 0) continue
                            output.write(buffer, 0, read)
                            written += read
                            if (total > 0) {
                                val progress = ((written * 100) / total).toInt().coerceIn(0, 100)
                                val now = System.currentTimeMillis()
                                if (progress != lastReportedProgress &&
                                    (progress - lastReportedProgress >= 3 ||
                                        now - lastReportTime >= 400L ||
                                        progress == 100)
                                ) {
                                    lastReportedProgress = progress
                                    lastReportTime = now
                                    downloads.updateProgress(trackId, progress, now)
                                    setProgress(workDataOf(KEY_PROGRESS to progress, KEY_TOTAL to total))
                                }
                            }
                        }
                    }

                    if (written <= 0L) throw IOException("Получен пустой аудиофайл")
                    if (isStopped || !isActive) throw CancellationException("Загрузка отменена")
                    markReady(outputTarget, isVideo = false)

                    val now = System.currentTimeMillis()
                    downloads.updateProgress(trackId, 100, now)
                    downloads.updateResult(trackId, DownloadEntity.STATUS_DONE, outputTarget.toString(), now)
                    val existingSaved = container.database.savedTracks().byId(trackId)
                    container.database.savedTracks().upsert(
                        existingSaved?.copy(
                            playbackUri = url,
                            isLocal = true,
                            artistId = artistId,
                            isVideo = false,
                        )
                            ?: SavedTrackEntity(
                                id = trackId,
                                title = title,
                                artist = artist,
                                album = album,
                                albumKey = albumKey,
                                artworkUri = artwork,
                                playbackUri = url,
                                sourceId = sourceId,
                                sourceName = sourceName,
                                artistId = artistId,
                                isVideo = false,
                                durationMs = durationMs,
                                trackNumber = trackNumber,
                                year = year,
                                isLocal = true,
                                isLive = false,
                                addedAt = now,
                            ),
                    )
                    target = null
                    artwork?.let { artUrl ->
                        val coverKey = albumKey?.takeIf { it.isNotBlank() }
                            ?: lyricsKey?.takeIf { it.isNotBlank() }
                        coverKey?.let { key ->
                            runCatching { container.covers.save(key, artUrl) }
                        }
                    }
                    return@withContext Result.success()
                } finally {
                    runCatching { source.close() }
                }
            }

            var response = executeDownload(resolvedUrl)

            // Если кэшированная ссылка YouTube/SoundCloud/Tidal протухла (403/410) — переполучаем свежую
            if (!response.isSuccessful && response.code in listOf(403, 410) && NewPipeBridge.isLazyUri(url)) {
                response.close()
                resolvedUrl = resolveUrl(
                    url = url,
                    forceRefresh = true,
                    quality = downloadQuality,
                    option = selectedOption,
                    sourceId = sourceId,
                    sourceName = sourceName,
                    isVideo = isVideo,
                    trackId = trackId,
                    title = title,
                    artist = artist,
                    registry = container.registry,
                )
                response = executeDownload(resolvedUrl)
            }

            response.use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                val body = resp.body ?: throw IOException("Пустой ответ сервера")
                val total = body.contentLength().takeIf { it > 0 } ?: 0L
                val mime = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
                val extension = extensionFor(resolvedUrl, mime, isVideo)

                target = createTargetUri(
                    title, artist, album, mime, extension, downloadFolder, isVideo,
                )
                    ?: throw IOException("Не удалось создать файл для сохранения")
                val outputTarget = target ?: throw IOException("Не удалось создать файл для сохранения")

                var written = 0L
                var lastReportedProgress = -1
                var lastReportTime = 0L

                val source = body.source()
                val sink = openOutput(outputTarget) ?: throw IOException("Нет доступа на запись файла")
                sink.use { output ->
                    val buffer = okio.Buffer()
                    while (true) {
                        if (isStopped || !isActive) {
                            throw CancellationException("Загрузка отменена")
                        }
                        val read = source.read(buffer, 64 * 1024)
                        if (read == -1L) break
                        output.write(buffer.readByteArray())
                        written += read
                        if (total > 0) {
                            val progress = ((written * 100) / total).toInt().coerceIn(0, 100)
                            val now = System.currentTimeMillis()
                            if (progress != lastReportedProgress && (progress - lastReportedProgress >= 3 || now - lastReportTime >= 400L || progress == 100)) {
                                lastReportedProgress = progress
                                lastReportTime = now
                                downloads.updateProgress(trackId, progress, now)
                                setProgress(workDataOf(KEY_PROGRESS to progress, KEY_TOTAL to total))
                            }
                        }
                    }
                }

                if (written <= 0L) throw IOException("Получен пустой аудиофайл")
                if (isStopped || !isActive) throw CancellationException("Загрузка отменена")
                markReady(outputTarget, isVideo)

                val now = System.currentTimeMillis()
                downloads.updateProgress(trackId, 100, now)
                downloads.updateResult(trackId, DownloadEntity.STATUS_DONE, outputTarget.toString(), now)

                // Оставляем в saved_tracks сетевую ссылку: LibraryRepository
                // подставит локальный файл, только если он реально существует.
                // Так очистка кэша или удаление файла не ломает воспроизведение.
                val existingSaved = container.database.savedTracks().byId(trackId)
                container.database.savedTracks().upsert(
                    existingSaved?.copy(
                        playbackUri = url,
                        isLocal = true,
                        artistId = artistId,
                        isVideo = isVideo,
                    ) ?: SavedTrackEntity(
                        id = trackId,
                        title = title,
                        artist = artist,
                        album = album,
                        albumKey = albumKey,
                        artworkUri = artwork,
                        playbackUri = url,
                        sourceId = sourceId,
                        sourceName = sourceName,
                        artistId = artistId,
                        isVideo = isVideo,
                        durationMs = durationMs,
                        trackNumber = trackNumber,
                        year = year,
                        isLocal = true,
                        isLive = false,
                        addedAt = now,
                    )
                )
                target = null

                artwork?.let { artUrl ->
                    // Обложка альбома общая: один файл на albumKey, а не копия на каждый трек.
                    val coverKey = albumKey?.takeIf { it.isNotBlank() }
                        ?: lyricsKey?.takeIf { it.isNotBlank() }
                    coverKey?.let { key ->
                        runCatching { container.covers.save(key, artUrl) }
                    }
                }
            }
            Result.success()
        } catch (e: CancellationException) {
            target?.let(::cleanupFailedTarget)
            if (isStopped || !isActive) {
                downloads.updateStatus(
                    trackId,
                    DownloadEntity.STATUS_FAILED,
                    0,
                    "Загрузка прервана",
                    System.currentTimeMillis(),
                )
            }
            throw e
        } catch (e: Exception) {
            target?.let(::cleanupFailedTarget)
            if (isStopped || !isActive) {
                downloads.updateStatus(
                    trackId,
                    DownloadEntity.STATUS_FAILED,
                    0,
                    "Загрузка прервана",
                    System.currentTimeMillis(),
                )
                return@withContext Result.failure()
            }
            downloads.updateStatus(
                trackId,
                DownloadEntity.STATUS_FAILED,
                0,
                e.message ?: e.javaClass.simpleName,
                System.currentTimeMillis(),
            )
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        } finally {
            callWatcher.cancel()
            activeCall = null
        }
    }

    private suspend fun resolveUrl(
        url: String,
        forceRefresh: Boolean,
        quality: StreamQuality,
        option: DownloadOption?,
        sourceId: String,
        sourceName: String,
        isVideo: Boolean,
        trackId: String,
        title: String,
        artist: String,
        registry: SourceRegistry,
    ): String {
        if (!NewPipeBridge.isLazyUri(url)) return url
        val track = Track(
            id = trackId,
            title = title,
            artist = artist,
            playbackUri = url,
            sourceId = sourceId,
            sourceName = sourceName,
            isVideo = isVideo,
        )
        return registry.resolveDownload(
            track = track,
            option = option,
            forceRefresh = forceRefresh,
            quality = quality,
        ) ?: throw IOException(
            if (isVideo) "Не удалось получить выбранное видео" else "Не удалось получить аудиопоток",
        )
    }

    private fun executeDownload(resolvedUrl: String): Response {
        val builder = Request.Builder()
            .url(resolvedUrl)
            .header("User-Agent", Http.BROWSER_USER_AGENT)
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
        // YouTube проверяет origin/referer даже для части googlevideo-потоков.
        if (resolvedUrl.contains("googlevideo.com") || resolvedUrl.contains("youtube.com")) {
            builder.header("Referer", "https://www.youtube.com/")
            builder.header("Origin", "https://www.youtube.com")
        }
        EclipsePluginManager.headersForResolvedUrl(resolvedUrl).forEach { (k, v) ->
            builder.header(k, v)
        }
        val call = Http.downloadClient.newCall(builder.build())
        activeCall = call
        return call.execute()
    }

    // ----------------------------------------------------------- File / MediaStore

    private fun createTargetUri(
        title: String,
        artist: String,
        album: String?,
        mime: String?,
        extension: String,
        folder: String,
        isVideo: Boolean,
    ): Uri? {
        val mediaStoreUri = runCatching {
            insertMediaStorePending(title, artist, album, mime, extension, folder, isVideo)
        }.getOrNull()
        if (mediaStoreUri != null) return mediaStoreUri

        // Резервное сохранение в приватную директорию Music/Movies приложения
        // (всегда работает без разрешений).
        return runCatching {
            createAppPrivateFileUri(title, extension, folder, isVideo)
        }.getOrNull()
    }

    private fun insertMediaStorePending(
        title: String,
        artist: String,
        album: String?,
        mime: String?,
        extension: String,
        folder: String,
        isVideo: Boolean,
    ): Uri? {
        val resolver = applicationContext.contentResolver
        val safeTitle = sanitizeName(title)
        val fileName = "$safeTitle.$extension"
        val mimeType = mime?.takeIf {
            if (isVideo) it.startsWith("video/") else it.startsWith("audio/")
        } ?: guessMime(extension, isVideo)
        val directory = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC

        return if (Build.VERSION.SDK_INT >= 29) {
            val collection = if (isVideo) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$directory/$folder")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
                put(MediaStore.MediaColumns.TITLE, safeTitle)
                put(MediaStore.Audio.Media.ARTIST, artist.ifBlank { "Неизвестный исполнитель" })
                put(MediaStore.Audio.Media.ALBUM, album ?: "Expressive Music")
            }
            resolver.insert(collection, values)
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(directory),
                folder,
            )
            if (!dir.exists() && !dir.mkdirs()) return null
            var file = File(dir, fileName)
            var index = 1
            while (file.exists()) file = File(dir, "$safeTitle ($index).$extension").also { index++ }
            val collection = if (isVideo) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DATA, file.absolutePath)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.TITLE, safeTitle)
                put(MediaStore.Audio.Media.ARTIST, artist.ifBlank { "Неизвестный исполнитель" })
                put(MediaStore.Audio.Media.ALBUM, album ?: "Expressive Music")
            }
            resolver.insert(collection, values)
        }
    }

    private fun createAppPrivateFileUri(
        title: String,
        extension: String,
        folder: String,
        isVideo: Boolean,
    ): Uri {
        val directory = if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC
        val baseDir = applicationContext.getExternalFilesDir(directory)
            ?: applicationContext.filesDir
        val dir = File(baseDir, folder)
        if (!dir.exists()) dir.mkdirs()
        val safeTitle = sanitizeName(title)
        var file = File(dir, "$safeTitle.$extension")
        var index = 1
        while (file.exists()) {
            file = File(dir, "$safeTitle ($index).$extension")
            index++
        }
        return Uri.fromFile(file)
    }

    private fun openOutput(uri: Uri): OutputStream? =
        if (uri.scheme == "file") {
            uri.path?.let { FileOutputStream(File(it)) }
        } else {
            applicationContext.contentResolver.openOutputStream(uri, "w")
        }

    private fun markReady(uri: Uri, isVideo: Boolean) {
        if (uri.scheme != "file" && Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            runCatching {
                applicationContext.contentResolver.update(uri, values, null, null)
            }
        }
    }

    private fun cleanupFailedTarget(uri: Uri) {
        runCatching {
            if (uri.scheme == "file") {
                uri.path?.let { File(it).delete() }
            } else {
                applicationContext.contentResolver.delete(uri, null, null)
            }
        }
    }

    companion object {
        const val KEY_TRACK_ID = "track_id"
        const val KEY_URL = "url"
        const val KEY_TITLE = "title"
        const val KEY_ARTIST = "artist"
        const val KEY_ALBUM = "album"
        const val KEY_ALBUM_KEY = "album_key"
        const val KEY_ARTWORK = "artwork"
        const val KEY_LYRICS_KEY = "lyrics_key"
        const val KEY_IS_LOCAL = "is_local"
        const val KEY_DURATION_MS = "duration_ms"
        const val KEY_TRACK_NUMBER = "track_number"
        const val KEY_YEAR = "year"
        const val KEY_SOURCE_ID = "source_id"
        const val KEY_SOURCE_NAME = "source_name"
        const val KEY_ARTIST_ID = "artist_id"
        const val KEY_IS_VIDEO = "is_video"
        const val KEY_QUALITY = "quality"
        const val KEY_OPTION_ID = "option_id"
        const val KEY_OPTION_KIND = "option_kind"
        const val KEY_OPTION_CODEC = "option_codec"
        const val KEY_OPTION_BITRATE = "option_bitrate"
        const val KEY_OPTION_HEIGHT = "option_height"
        const val KEY_PROGRESS = "progress"
        const val KEY_TOTAL = "total"

        internal fun sanitizeName(title: String): String =
            title.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(80).ifBlank { "track" }

        internal fun extensionFor(
            resolvedUrl: String,
            mime: String?,
            isVideo: Boolean = false,
        ): String {
            if (isVideo) {
                val videoByMime = when (mime) {
                    "video/mp4" -> "mp4"
                    "video/webm" -> "webm"
                    "video/x-matroska", "video/mkv" -> "mkv"
                    "video/quicktime" -> "mov"
                    else -> null
                }
                if (videoByMime != null) return videoByMime
                val fromVideoUrl = resolvedUrl.substringBefore('#').substringBefore('?')
                    .substringAfterLast('.', "").lowercase()
                return if (fromVideoUrl in setOf("mp4", "webm", "mkv", "mov")) {
                    fromVideoUrl
                } else {
                    "mp4"
                }
            }

            val byMime = when (mime) {
                "audio/mpeg", "audio/mp3" -> "mp3"
                "audio/mp4", "audio/aac", "audio/x-m4a" -> "m4a"
                "audio/ogg", "application/ogg", "audio/opus" -> "ogg"
                "audio/flac", "audio/x-flac" -> "flac"
                "audio/wav", "audio/x-wav" -> "wav"
                "audio/webm" -> "webm"
                else -> null
            }
            if (byMime != null) return byMime

            val fromUrl = resolvedUrl.substringBefore('#').substringBefore('?')
                .substringAfterLast('.', "").lowercase()
            if (fromUrl in setOf("mp3", "m4a", "aac", "ogg", "opus", "flac", "wav", "webm")) {
                return fromUrl
            }
            return "m4a"
        }

        internal fun guessMime(extension: String, isVideo: Boolean = false): String {
            if (isVideo) {
                return when (extension) {
                    "webm" -> "video/webm"
                    "mkv" -> "video/x-matroska"
                    "mov" -> "video/quicktime"
                    else -> "video/mp4"
                }
            }
            return when (extension) {
                "mp3" -> "audio/mpeg"
                "m4a", "aac" -> "audio/mp4"
                "ogg", "oga", "opus" -> "audio/ogg"
                "flac" -> "audio/flac"
                "wav" -> "audio/wav"
                "webm" -> "audio/webm"
                else -> "audio/mp4"
            }
        }
    }
}
