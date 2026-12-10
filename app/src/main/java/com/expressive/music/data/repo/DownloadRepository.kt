package com.expressive.music.data.repo

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.expressive.music.data.db.DownloadEntity
import com.expressive.music.data.db.MusicDatabase
import com.expressive.music.data.model.Track
import com.expressive.music.data.repo.Mappers.toDomain
import com.expressive.music.data.repo.Mappers.toEntity
import com.expressive.music.data.source.DownloadOption
import com.expressive.music.data.source.DownloadOptions
import com.expressive.music.data.source.SourceRegistry
import com.expressive.music.data.source.StreamQuality
import com.expressive.music.download.DownloadWorker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import java.io.File

/** Состояние диалога: конкретные варианты уже загружены у источника. */
data class DownloadPrompt(
    val track: Track,
    val options: DownloadOptions,
    val initialOption: DownloadOption?,
)

/**
 * Очередь загрузок: офлайн-копии треков попадают в Music/Expressive
 * (с резервным сохранением в память приложения) и сразу видны в медиатеке.
 *
 * Один и тот же метод [request] используется всеми экранами. Для источников
 * с несколькими вариантами качества он поднимает [qualityPrompt], а AppRoot
 * показывает выразительный диалог выбора. Если выбор не нужен — сразу ставит
 * задачу в очередь.
 */
class DownloadRepository(
    private val context: Context,
    private val db: MusicDatabase,
    private val preferences: PreferencesRepository,
    private val registry: SourceRegistry,
) {

    private val workManager: WorkManager get() = WorkManager.getInstance(context)

    private val _qualityPrompt = MutableStateFlow<DownloadPrompt?>(null)
    val qualityPrompt: StateFlow<DownloadPrompt?> = _qualityPrompt.asStateFlow()

    fun observe(): Flow<List<DownloadEntity>> = db.downloads().observeAll()

    fun observeTrack(trackId: String): Flow<DownloadEntity?> =
        db.downloads().observeByTrackId(trackId)

    suspend fun statusOf(trackId: String): DownloadEntity? = db.downloads().byId(trackId)

    suspend fun isDownloaded(trackId: String): Boolean =
        db.downloads().byId(trackId)?.status == DownloadEntity.STATUS_DONE

    /** Точка входа для всех кнопок «Скачать»: строит меню реальных вариантов. */
    suspend fun request(track: Track) {
        val existing = db.downloads().byId(track.id)
        if (existing != null) {
            if (existing.status == DownloadEntity.STATUS_DONE && !existing.localUri.isNullOrBlank()) return
            if (existing.status == DownloadEntity.STATUS_QUEUED ||
                existing.status == DownloadEntity.STATUS_RUNNING
            ) {
                return
            }
        }

        val options = runCatching { registry.downloadOptions(track) }
            .getOrDefault(DownloadOptions.EMPTY)
        val preferredQuality = preferences.downloadQualityOnce()
        val rememberedId = preferences.downloadOptionOnce()
            ?.takeIf { it.startsWith("${track.sourceId}|") }
            ?.substringAfter('|')
        val remembered = options.optionById(rememberedId)

        // Видео всегда требует явного выбора «аудио или видео»: это принципиально
        // разные файлы. Аудио спрашиваем, только если есть что выбирать.
        val askAudio = preferences.askDownloadQualityOnce() && options.audio.size > 1
        val askVideo = track.isVideo && options.hasVideo
        if (!askAudio && !askVideo) {
            enqueue(
                track = track,
                option = remembered?.takeUnless { it.isVideo }
                    ?: options.defaultAudio(preferredQuality),
                quality = preferredQuality,
            )
            return
        }

        val initial = if (askVideo) {
            options.defaultVideo() ?: options.defaultAudio(preferredQuality)
        } else {
            remembered?.takeUnless { it.isVideo } ?: options.defaultAudio(preferredQuality)
        }
        _qualityPrompt.value = DownloadPrompt(
            track = track,
            options = options,
            initialOption = initial,
        )
    }

    fun dismissQualityPrompt() {
        _qualityPrompt.value = null
    }

    suspend fun confirmQuality(
        prompt: DownloadPrompt,
        option: DownloadOption,
        rememberChoice: Boolean,
    ) {
        _qualityPrompt.value = null
        if (rememberChoice) {
            preferences.setDownloadOption(option.id, prompt.track.sourceId)
        }
        enqueue(
            track = prompt.track,
            option = option,
            quality = preferences.downloadQualityOnce(),
        )
    }

    suspend fun enqueue(
        track: Track,
        option: DownloadOption? = null,
        quality: StreamQuality? = null,
    ) {
        val existing = db.downloads().byId(track.id)
        if (existing?.status == DownloadEntity.STATUS_DONE && !existing.localUri.isNullOrBlank()) return

        // Сохраняем метаданные трека в библиотеке, чтобы он был доступен в Треках, Альбомах и Артистах
        db.savedTracks().upsert(track.toEntity())

        db.downloads().upsert(
            DownloadEntity(
                trackId = track.id,
                title = track.title,
                artist = track.artist,
                album = track.album,
                status = DownloadEntity.STATUS_QUEUED,
                progress = 0,
                error = null,
                artworkUri = track.artworkUri,
                localUri = existing?.localUri,
                updatedAt = System.currentTimeMillis(),
            )
        )

        val requestedQuality = quality ?: preferences.downloadQualityOnce()
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(
                workDataOf(
                    DownloadWorker.KEY_TRACK_ID to track.id,
                    DownloadWorker.KEY_URL to track.playbackUri,
                    DownloadWorker.KEY_TITLE to track.title,
                    DownloadWorker.KEY_ARTIST to track.artist,
                    DownloadWorker.KEY_ALBUM to track.album,
                    DownloadWorker.KEY_ALBUM_KEY to track.albumKey,
                    DownloadWorker.KEY_ARTWORK to track.artworkUri,
                    DownloadWorker.KEY_LYRICS_KEY to track.lyricsKey,
                    DownloadWorker.KEY_IS_LOCAL to track.isLocal,
                    DownloadWorker.KEY_IS_VIDEO to track.isVideo,
                    DownloadWorker.KEY_ARTIST_ID to track.artistId,
                    DownloadWorker.KEY_DURATION_MS to (track.durationMs ?: -1L),
                    DownloadWorker.KEY_TRACK_NUMBER to (track.trackNumber ?: -1),
                    DownloadWorker.KEY_YEAR to track.year,
                    DownloadWorker.KEY_SOURCE_ID to track.sourceId,
                    DownloadWorker.KEY_SOURCE_NAME to track.sourceName,
                    DownloadWorker.KEY_QUALITY to requestedQuality.id,
                    DownloadWorker.KEY_OPTION_ID to option?.id,
                    DownloadWorker.KEY_OPTION_KIND to option?.kind?.name,
                    DownloadWorker.KEY_OPTION_CODEC to option?.codec,
                    DownloadWorker.KEY_OPTION_BITRATE to (option?.bitrateKbps ?: -1),
                    DownloadWorker.KEY_OPTION_HEIGHT to (option?.height ?: -1),
                )
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .addTag(TAG)
            .addTag(tagFor(track.id))
            .build()

        if (preferences.parallelDownloadsOnce()) {
            // Экспериментальный режим: каждая загрузка — независимая параллельная задача.
            workManager.enqueueUniqueWork(uniqueName(track.id), ExistingWorkPolicy.REPLACE, request)
        } else {
            // Обычный режим: одна последовательная очередь, чтобы не перегружать сеть.
            workManager.enqueueUniqueWork(QUEUE_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }

    /** Повторить одну неудачную загрузку, используя сохранённые метаданные трека. */
    suspend fun retry(trackId: String) {
        val saved = db.savedTracks().byId(trackId) ?: return
        enqueue(saved.toDomain())
    }

    suspend fun retryAllFailed() {
        observe().first()
            .filter { it.status == DownloadEntity.STATUS_FAILED }
            .forEach { retry(it.trackId) }
    }

    suspend fun remove(trackId: String, removeFromLibrary: Boolean = false) {
        val entity = db.downloads().byId(trackId)
        val saved = db.savedTracks().byId(trackId)
        workManager.cancelAllWorkByTag(tagFor(trackId))
        workManager.cancelUniqueWork(uniqueName(trackId))
        deleteLocalFile(entity?.localUri)
        db.downloads().delete(trackId)

        // Загрузка автоматически добавляет трек в медиатеку. При удалении
        // завершённой загрузки убираем и эту запись, если пользователь не
        // сохранил трек отдельно в избранное или плейлист. Явное удаление из
        // медиатеки (removeFromLibrary = true) не оставляет запись нигде.
        if (saved != null && (entity?.status == DownloadEntity.STATUS_DONE || removeFromLibrary)) {
            val keep = !removeFromLibrary && (
                db.favorites().isFavorite(trackId) ||
                    db.playlists().countRefsForTrack(trackId) > 0
                )
            if (keep) {
                db.savedTracks().upsert(saved.copy(isLocal = false))
            } else {
                db.favorites().remove(trackId)
                db.playlists().removeAllRefsForTrack(trackId)
                db.savedTracks().delete(trackId)
            }
        }
    }

    /**
     * Отменяет активную или ожидающую загрузку и сразу убирает её из очереди.
     * Worker дополнительно проверяет отмену во время чтения и удаляет недописанный файл.
     */
    suspend fun cancel(trackId: String) {
        val entity = db.downloads().byId(trackId)
        workManager.cancelAllWorkByTag(tagFor(trackId))
        workManager.cancelUniqueWork(uniqueName(trackId))

        if (entity != null &&
            (entity.status == DownloadEntity.STATUS_QUEUED ||
                entity.status == DownloadEntity.STATUS_RUNNING)
        ) {
            deleteLocalFile(entity.localUri)
            db.downloads().delete(trackId)
        }
    }

    suspend fun cancelAll() {
        val active = db.downloads().active()
        workManager.cancelAllWorkByTag(TAG)
        workManager.cancelUniqueWork(QUEUE_NAME)

        active.forEach { entity ->
            deleteLocalFile(entity.localUri)
            db.downloads().delete(entity.trackId)
        }
    }

    private fun deleteLocalFile(uri: String?) {
        uri?.takeIf { it.isNotBlank() }?.let {
            runCatching {
                val parsed = Uri.parse(it)
                if (parsed.scheme == "file") {
                    parsed.path?.let { path -> File(path).delete() }
                } else {
                    val deleted = runCatching {
                        context.contentResolver.delete(parsed, null, null)
                    }.getOrDefault(0)
                    if (deleted == 0) {
                        // Некоторые прошивки не удаляют запись по content-URI,
                        // но отдают реальный путь через _data.
                        runCatching {
                            context.contentResolver.query(
                                parsed,
                                arrayOf(MediaStore.MediaColumns.DATA),
                                null,
                                null,
                                null,
                            )?.use { cursor ->
                                if (cursor.moveToFirst()) {
                                    cursor.getString(0)?.let { path -> File(path).delete() }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun uniqueName(trackId: String) = "download:$trackId"

    private fun tagFor(trackId: String) = "download-track:$trackId"

    companion object {
        const val TAG = "expressive-downloads"
        const val QUEUE_NAME = "expressive-downloads-queue"
    }
}
