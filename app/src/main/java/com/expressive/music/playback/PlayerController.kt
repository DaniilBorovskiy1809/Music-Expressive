package com.expressive.music.playback

import android.content.ComponentName
import android.content.Context
import android.view.TextureView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.expressive.music.data.model.Track
import com.expressive.music.data.repo.PreferencesRepository
import com.expressive.music.data.source.AudioFormatSnapshot
import com.expressive.music.data.source.LocalAudioInspector
import com.expressive.music.data.source.NewPipeBridge
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class PlayerUiState(
    val isConnected: Boolean = false,
    val isPlaying: Boolean = false,
    val current: Track? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val queue: List<Track> = emptyList(),
    val queueIndex: Int = -1,
    val playbackSpeed: Float = 1f,
    val sleepTimerRemainingMs: Long? = null,
    val sleepTimerEndOfTrack: Boolean = false,
    val sleepTimerExpired: Boolean = false,
    val audioFormat: AudioFormatSnapshot? = null,
    val error: String? = null,
) {
    val hasTrack: Boolean get() = current != null

    fun isActive(track: Track): Boolean = current?.id == track.id
}

/**
 * Тонкая обёртка над MediaController: единое состояние плеера для UI,
 * очередь, режимы повтора/перемешивания.
 */
class PlayerController(
    context: Context,
    private val preferences: PreferencesRepository? = null,
    private val playbackFallback: (suspend (Track) -> Track?)? = null,
) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private var videoTextureView: TextureView? = null
    private var positionJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var sleepTimerEndMs: Long? = null
    private var sleepEndOfTrack = false
    private var lastSleepMinutes: Int? = null
    private var lastSleepWasEndOfTrack = false
    private var sleepVolume = 1f
    private var recoveringLocal = false
    var onTrackChanged: ((Track) -> Unit)? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            sync()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (sleepEndOfTrack && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                finishSleepTimer()
            }
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            _state.update { it.copy(error = error.errorCodeName) }
            val current = _state.value.current
            if (current != null && current.isLocal && !recoveringLocal) {
                recoveringLocal = true
                scope.launch {
                    val fallback = runCatching { playbackFallback?.invoke(current) }.getOrNull()
                    val recovered = if (fallback != null && NewPipeBridge.isLazyUri(fallback.playbackUri)) {
                        runCatching { NewPipeBridge.resolveTrack(fallback) }.getOrNull()
                    } else {
                        fallback
                    }
                    val c = controller
                    if (
                        recovered != null &&
                        recovered.playbackUri.isNotBlank() &&
                        recovered.playbackUri != current.playbackUri &&
                        !NewPipeBridge.isLazyUri(recovered.playbackUri) &&
                        c != null &&
                        c.currentMediaItemIndex >= 0
                    ) {
                        c.replaceMediaItem(
                            c.currentMediaItemIndex,
                            TrackCodec.toMediaItem(recovered),
                        )
                        c.prepare()
                        c.play()
                    }
                    recoveringLocal = false
                }
            }
        }
    }

    suspend fun connect() {
        if (controller != null) {
            sync()
            return
        }
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val mediaController = awaitController(appContext, token)
        controller = mediaController
        mediaController.addListener(listener)
        videoTextureView?.let { mediaController.setVideoTextureView(it) }
        _state.update { it.copy(isConnected = true, error = null) }
        sync()
        startPositionUpdates()
    }

    private fun startPositionUpdates() {
        if (positionJob?.isActive == true) return
        positionJob = scope.launch {
            while (isActive) {
                delay(500)
                val c = controller ?: continue
                _state.update {
                    it.copy(
                        positionMs = c.currentPosition.coerceAtLeast(0L),
                        durationMs = c.duration.takeIf { d -> d > 0 } ?: it.durationMs,
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------ public API

    fun setVideoTextureView(view: TextureView) {
        videoTextureView = view
        controller?.setVideoTextureView(view)
    }

    fun clearVideoTextureView() {
        val view = videoTextureView
        videoTextureView = null
        if (view != null) controller?.clearVideoTextureView(view)
    }

    private var playResolveJob: Job? = null

    fun playAll(tracks: List<Track>, startIndex: Int = 0, shuffle: Boolean = false) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        val index = startIndex.coerceIn(0, tracks.lastIndex)
        val needsResolve = tracks.any { NewPipeBridge.isLazyUri(it.playbackUri) }
        val needsLocalArt = LocalAudioInspector.isLocalArtUri(tracks[index].artworkUri)
        if (!needsResolve && !needsLocalArt) {
            c.shuffleModeEnabled = shuffle
            c.setMediaItems(tracks.map(TrackCodec::toMediaItem), index, 0L)
            c.prepare()
            c.play()
            _state.update { it.copy(error = null) }
            return
        }

        // Мгновенно показываем выбранный трек в UI и асинхронно получаем прямой аудиопоток/обложку
        playResolveJob?.cancel()
        _state.update { it.copy(current = tracks[index], queue = tracks, queueIndex = index, error = null) }
        playResolveJob = scope.launch {
            val resolvedStream = if (NewPipeBridge.isLazyUri(tracks[index].playbackUri)) {
                NewPipeBridge.resolveTrack(tracks[index])
            } else {
                tracks[index]
            }
            if (NewPipeBridge.isLazyUri(resolvedStream.playbackUri)) {
                _state.update { it.copy(error = "Не удалось получить аудиопоток трека") }
                return@launch
            }
            val primary = if (LocalAudioInspector.isLocalArtUri(resolvedStream.artworkUri)) {
                val fileArt = withContext(Dispatchers.IO) {
                    LocalAudioInspector.resolvePlayableArtUri(appContext, resolvedStream.artworkUri)
                }
                if (fileArt != null) resolvedStream.copy(artworkUri = fileArt) else resolvedStream
            } else {
                resolvedStream
            }
            val updated = tracks.toMutableList()
            updated[index] = primary
            c.shuffleModeEnabled = shuffle
            c.setMediaItems(updated.map(TrackCodec::toMediaItem), index, 0L)
            c.prepare()
            c.play()

            // Фоново подгружаем потоки для следующих треков очереди
            for (i in updated.indices) {
                if (i == index) continue
                val t = updated[i]
                if (!NewPipeBridge.isLazyUri(t.playbackUri)) continue
                val resolved = NewPipeBridge.resolveTrack(t)
                if (!NewPipeBridge.isLazyUri(resolved.playbackUri) && i < c.mediaItemCount) {
                    c.replaceMediaItem(i, TrackCodec.toMediaItem(resolved))
                }
            }
        }
    }

    fun playTrack(track: Track, queue: List<Track> = listOf(track)) {
        val index = queue.indexOfFirst { it.id == track.id }.takeIf { it >= 0 } ?: 0
        playAll(if (queue.isEmpty()) listOf(track) else queue, index)
    }

    /** Готовит очередь и показывает текущий трек, не запуская воспроизведение. */
    fun prepareAll(tracks: List<Track>, startIndex: Int = 0) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        val index = startIndex.coerceIn(0, tracks.lastIndex)
        c.setMediaItems(tracks.map(TrackCodec::toMediaItem), index, 0L)
        c.prepare()
        c.pause()
        sync()
    }

    fun playFromQueue(index: Int) {
        val c = controller ?: return
        val item = if (index in 0 until c.mediaItemCount) TrackCodec.fromMediaItem(c.getMediaItemAt(index)) else null
        if (item != null && NewPipeBridge.isLazyUri(item.playbackUri)) {
            scope.launch {
                val resolved = NewPipeBridge.resolveTrack(item)
                if (!NewPipeBridge.isLazyUri(resolved.playbackUri) && index < c.mediaItemCount) {
                    c.replaceMediaItem(index, TrackCodec.toMediaItem(resolved))
                }
                c.seekTo(index, 0L)
                c.prepare()
                c.play()
            }
        } else {
            c.seekTo(index, 0L)
            c.prepare()
            c.play()
        }
    }

    fun playNext(track: Track) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) {
            playAll(listOf(track))
            return
        }
        val insertIndex = (c.currentMediaItemIndex + 1).coerceIn(0, c.mediaItemCount)
        scope.launch {
            val resolved = NewPipeBridge.resolveTrack(track)
            val safeIndex = insertIndex.coerceIn(0, c.mediaItemCount)
            c.addMediaItem(safeIndex, TrackCodec.toMediaItem(resolved))
            sync()
        }
    }

    fun removeFromQueue(index: Int) {
        val c = controller ?: return
        if (index !in 0 until c.mediaItemCount) return
        if (index == c.currentMediaItemIndex && c.mediaItemCount == 1) {
            c.stop()
            c.clearMediaItems()
        } else {
            c.removeMediaItem(index)
        }
        sync()
    }

    fun clearQueue() {
        val c = controller ?: return
        c.stop()
        c.clearMediaItems()
        sleepEndOfTrack = false
        _state.update {
            it.copy(
                current = null,
                queue = emptyList(),
                queueIndex = -1,
                positionMs = 0L,
                durationMs = 0L,
                sleepTimerEndOfTrack = false,
            )
        }
        sync()
    }

    fun addToQueue(track: Track) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) {
            playAll(listOf(track))
            return
        }
        scope.launch {
            val resolved = NewPipeBridge.resolveTrack(track)
            c.addMediaItem(c.mediaItemCount, TrackCodec.toMediaItem(resolved))
            sync()
        }
    }

    fun addAllToQueue(tracks: List<Track>) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        if (c.mediaItemCount == 0) {
            playAll(tracks)
            return
        }
        c.addMediaItems(c.mediaItemCount, tracks.map(TrackCodec::toMediaItem))
        sync()
    }

    fun togglePlayPause() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else c.play()
    }

    fun next() {
        controller?.let {
            it.seekToNextMediaItem()
            if (!it.isPlaying) {
                it.prepare()
                it.play()
            }
        }
    }

    fun previous() {
        controller?.let {
            it.seekToPrevious()
            if (!it.isPlaying) {
                it.prepare()
                it.play()
            }
        }
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs)
        sync()
    }

    fun setShuffle(enabled: Boolean) {
        controller?.shuffleModeEnabled = enabled
        sync()
    }

    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        sync()
    }

    fun stop() {
        controller?.stop()
        sync()
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        controller?.setPlaybackSpeed(clamped)
        _state.update { it.copy(playbackSpeed = clamped) }
    }

    fun cyclePlaybackSpeed() {
        val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
        val current = _state.value.playbackSpeed
        val next = speeds.firstOrNull { it > current + 0.05f } ?: speeds.first()
        setPlaybackSpeed(next)
    }

    /** Устанавливает таймер сна на [minutes] минут (null или 0 — выключить). */
    fun setSleepTimer(minutes: Int?) {
        sleepTimerJob?.cancel()
        restoreSleepVolume()
        if (minutes == null || minutes <= 0) {
            sleepTimerEndMs = null
            sleepEndOfTrack = false
            lastSleepMinutes = null
            lastSleepWasEndOfTrack = false
            _state.update {
                it.copy(
                    sleepTimerRemainingMs = null,
                    sleepTimerEndOfTrack = false,
                    sleepTimerExpired = false,
                )
            }
            return
        }
        val c = controller
        sleepVolume = c?.volume ?: 1f
        sleepEndOfTrack = false
        lastSleepMinutes = minutes
        lastSleepWasEndOfTrack = false
        val endMs = System.currentTimeMillis() + minutes * 60_000L
        sleepTimerEndMs = endMs
        _state.update {
            it.copy(
                sleepTimerRemainingMs = minutes * 60_000L,
                sleepTimerEndOfTrack = false,
                sleepTimerExpired = false,
            )
        }
        sleepTimerJob = scope.launch {
            val fade = preferences?.sleepFadeOnce() ?: true
            while (isActive) {
                val remaining = (endMs - System.currentTimeMillis()).coerceAtLeast(0L)
                if (remaining == 0L) {
                    finishSleepTimer()
                    break
                }
                if (fade && remaining <= 15_000L && c != null) {
                    val factor = (remaining / 15_000f).coerceIn(0f, 1f)
                    c.volume = sleepVolume * factor
                }
                _state.update { it.copy(sleepTimerRemainingMs = remaining) }
                delay(500L)
            }
        }
    }

    /** Режим «доиграть текущий трек и остановиться». */
    fun setSleepTimerEndOfTrack() {
        sleepTimerJob?.cancel()
        restoreSleepVolume()
        sleepTimerEndMs = null
        sleepEndOfTrack = true
        lastSleepMinutes = null
        lastSleepWasEndOfTrack = true
        _state.update {
            it.copy(
                sleepTimerRemainingMs = null,
                sleepTimerEndOfTrack = true,
                sleepTimerExpired = false,
            )
        }
    }

    /** Встряхивание после срабатывания: вернуть звук и перезапустить последний таймер. */
    fun restartAfterSleepTimer() {
        if (!_state.value.sleepTimerExpired) {
            controller?.play()
            return
        }
        restoreSleepVolume()
        controller?.play()
        when {
            lastSleepWasEndOfTrack -> setSleepTimerEndOfTrack()
            lastSleepMinutes != null -> setSleepTimer(lastSleepMinutes)
            else -> _state.update { it.copy(sleepTimerExpired = false) }
        }
    }

    private fun finishSleepTimer() {
        val c = controller ?: return
        c.pause()
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepTimerEndMs = null
        sleepEndOfTrack = false
        restoreSleepVolume()
        _state.update {
            it.copy(
                sleepTimerRemainingMs = null,
                sleepTimerEndOfTrack = false,
                sleepTimerExpired = true,
            )
        }
    }

    private fun restoreSleepVolume() {
        controller?.volume = sleepVolume.coerceIn(0f, 1f)
    }

    fun cycleSleepTimer() {
        val options = listOf(15, 30, 45, 60)
        val rem = _state.value.sleepTimerRemainingMs
        val next = if (rem == null) {
            options.first()
        } else {
            val remMin = (rem / 60_000L).toInt()
            options.firstOrNull { it > remMin + 2 }
        }
        setSleepTimer(next)
    }

    // ------------------------------------------------------------- internals

    private fun sync() {
        val c = controller ?: return
        val items = (0 until c.mediaItemCount).map { c.getMediaItemAt(it) }
        val queue = items.mapNotNull { TrackCodec.fromMediaItem(it) }
        val index = c.currentMediaItemIndex
        val current = items.getOrNull(index)?.let { TrackCodec.fromMediaItem(it) }
        val audioFormat = current?.let { extractAudioFormat(c, it.id) }

        _state.update {
            it.copy(
                isPlaying = c.isPlaying,
                current = current,
                positionMs = c.currentPosition.coerceAtLeast(0L),
                durationMs = c.duration.takeIf { d -> d > 0 } ?: it.durationMs,
                hasPrevious = c.hasPreviousMediaItem(),
                hasNext = c.hasNextMediaItem(),
                shuffle = c.shuffleModeEnabled,
                repeatMode = c.repeatMode,
                queue = queue,
                queueIndex = if (index in queue.indices) index else -1,
                audioFormat = audioFormat ?: it.audioFormat?.takeIf { af -> af.trackId == current?.id },
                isConnected = true,
            )
        }

        current?.let { track ->
            if (track.id != lastNotifiedTrackId) {
                lastNotifiedTrackId = track.id
                onTrackChanged?.invoke(track)
            }
        }
    }

    private fun extractAudioFormat(player: Player, trackId: String): AudioFormatSnapshot? {
        for (group in player.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO || !group.isSelected) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSelected(i)) continue
                val fmt = group.getTrackFormat(i)
                val codec = fmt.sampleMimeType?.let(LocalAudioInspector::formatMimeToCodec)
                    ?: fmt.codecs?.uppercase()?.takeIf { it.isNotBlank() }
                val bitrate = fmt.bitrate.takeIf { it != Format.NO_VALUE && it > 0 }?.div(1000)
                val sampleRate = fmt.sampleRate.takeIf { it != Format.NO_VALUE && it > 0 }
                val bitDepth = when (fmt.pcmEncoding) {
                    C.ENCODING_PCM_8BIT -> 8
                    C.ENCODING_PCM_16BIT -> 16
                    C.ENCODING_PCM_24BIT -> 24
                    C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 32
                    else -> null
                }
                if (codec != null || bitrate != null || sampleRate != null || bitDepth != null) {
                    return AudioFormatSnapshot(
                        trackId = trackId,
                        codec = codec,
                        bitrateKbps = bitrate,
                        sampleRateHz = sampleRate,
                        bitDepth = bitDepth,
                    )
                }
            }
        }
        return null
    }

    private var lastNotifiedTrackId: String? = null

    private suspend fun awaitController(context: Context, token: SessionToken): MediaController =
        suspendCancellableCoroutine { continuation ->
            val future = MediaController.Builder(context, token).buildAsync()
            val executor = Executor { runnable -> runnable.run() }
            future.addListener(
                {
                    try {
                        continuation.resume(future.get())
                    } catch (e: Exception) {
                        continuation.resumeWithException(e)
                    }
                },
                executor,
            )
            continuation.invokeOnCancellation { MediaController.releaseFuture(future) }
        }
}
