package com.expressive.music.playback

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.expressive.music.data.model.Track
import com.expressive.music.data.source.NewPipeBridge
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
    val error: String? = null,
) {
    val hasTrack: Boolean get() = current != null

    fun isActive(track: Track): Boolean = current?.id == track.id
}

/**
 * Тонкая обёртка над MediaController: единое состояние плеера для UI,
 * очередь, режимы повтора/перемешивания.
 */
class PlayerController(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private var positionJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var sleepTimerEndMs: Long? = null
    var onTrackChanged: ((Track) -> Unit)? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            sync()
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            _state.update { it.copy(error = error.errorCodeName) }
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

    private var playResolveJob: Job? = null

    fun playAll(tracks: List<Track>, startIndex: Int = 0, shuffle: Boolean = false) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        val index = startIndex.coerceIn(0, tracks.lastIndex)
        val needsResolve = tracks.any { NewPipeBridge.isLazyUri(it.playbackUri) }
        if (!needsResolve) {
            c.shuffleModeEnabled = shuffle
            c.setMediaItems(tracks.map(TrackCodec::toMediaItem), index, 0L)
            c.prepare()
            c.play()
            _state.update { it.copy(error = null) }
            return
        }

        // Мгновенно показываем выбранный трек в UI и асинхронно получаем прямой аудиопоток
        playResolveJob?.cancel()
        _state.update { it.copy(current = tracks[index], queue = tracks, queueIndex = index, error = null) }
        playResolveJob = scope.launch {
            val primary = NewPipeBridge.resolveTrack(tracks[index])
            if (NewPipeBridge.isLazyUri(primary.playbackUri)) {
                _state.update { it.copy(error = "Не удалось получить аудиопоток трека") }
                return@launch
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
        if (minutes == null || minutes <= 0) {
            sleepTimerEndMs = null
            _state.update { it.copy(sleepTimerRemainingMs = null) }
            return
        }
        val endMs = System.currentTimeMillis() + minutes * 60_000L
        sleepTimerEndMs = endMs
        _state.update { it.copy(sleepTimerRemainingMs = minutes * 60_000L) }
        sleepTimerJob = scope.launch {
            while (isActive) {
                val remaining = (endMs - System.currentTimeMillis()).coerceAtLeast(0L)
                if (remaining == 0L) {
                    controller?.pause()
                    sleepTimerEndMs = null
                    _state.update { it.copy(sleepTimerRemainingMs = null) }
                    break
                }
                _state.update { it.copy(sleepTimerRemainingMs = remaining) }
                delay(1000L)
            }
        }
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
