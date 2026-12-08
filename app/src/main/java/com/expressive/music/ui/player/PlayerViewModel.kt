package com.expressive.music.ui.player

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expressive.music.MusicApp
import com.expressive.music.data.db.DownloadEntity
import com.expressive.music.data.model.Lyrics
import com.expressive.music.data.model.Track
import com.expressive.music.data.source.NewPipeBridge
import com.expressive.music.playback.PlayerController
import com.expressive.music.playback.PlayerUiState
import com.expressive.music.ui.home.HomeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class LyricsUiState(
    val loading: Boolean = false,
    val lyrics: Lyrics? = null,
    val saved: Boolean = false,
    val error: String? = null,
)

data class ClipUiState(
    val loading: Boolean = false,
    val videoId: String? = null,
    val streamUrl: String? = null,
    val title: String? = null,
    val error: String? = null,
)

class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as MusicApp).container

    val playerState: StateFlow<PlayerUiState> = container.player.state
    val controller: PlayerController get() = container.player

    private val _lyricsState = MutableStateFlow(LyricsUiState())
    val lyricsState: StateFlow<LyricsUiState> = _lyricsState.asStateFlow()

    private val _clipState = MutableStateFlow(ClipUiState())
    val clipState: StateFlow<ClipUiState> = _clipState.asStateFlow()

    private val _favoriteIds = MutableStateFlow<Set<String>>(emptySet())
    val favoriteIds: StateFlow<Set<String>> = _favoriteIds.asStateFlow()

    private val _downloadedIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadedIds: StateFlow<Set<String>> = _downloadedIds.asStateFlow()

    private val _downloadRows = MutableStateFlow<Map<String, DownloadEntity>>(emptyMap())
    val downloadRows: StateFlow<Map<String, DownloadEntity>> = _downloadRows.asStateFlow()

    private val _radioLoading = MutableStateFlow(false)
    val radioLoading: StateFlow<Boolean> = _radioLoading.asStateFlow()

    val playlists = container.library.playlists()

    val sleepFade = container.preferences.sleepFade
    val sleepShake = container.preferences.sleepShake
    val wavySeekBar = container.preferences.wavySeekBar

    init {
        viewModelScope.launch {
            container.library.favoriteIds().collect { _favoriteIds.value = it }
        }
        viewModelScope.launch {
            container.downloads.observe().collect { rows ->
                _downloadRows.value = rows.associateBy { it.trackId }
                _downloadedIds.value = rows.filter { it.status == DownloadEntity.STATUS_DONE }
                    .map { it.trackId }.toSet()
            }
        }
        viewModelScope.launch {
            playerState
                .map { it.current?.id }
                .distinctUntilChanged()
                .collect { trackId ->
                    _clipState.value = ClipUiState()
                    if (trackId != null) loadLyrics()
                }
        }
    }

    fun currentTrack(): Track? = playerState.value.current

    fun loadLyrics(force: Boolean = false) {
        val track = playerState.value.current ?: return
        _lyricsState.value = _lyricsState.value.copy(loading = true, saved = false, error = null)
        viewModelScope.launch {
            val lyrics = runCatching {
                withContext(Dispatchers.IO) { container.lyrics.get(track, force) }
            }
            _lyricsState.value = lyrics.fold(
                onSuccess = { value -> LyricsUiState(loading = false, lyrics = value) },
                onFailure = { error ->
                    LyricsUiState(loading = false, lyrics = null, error = error.message)
                },
            )
        }
    }

    fun saveLyricsLocally() {
        val track = playerState.value.current ?: return
        val lyrics = _lyricsState.value.lyrics ?: return
        viewModelScope.launch {
            val saved = runCatching {
                withContext(Dispatchers.IO) { container.lyrics.saveLocalCopy(track, lyrics) }
            }
            _lyricsState.value = _lyricsState.value.copy(saved = saved.isSuccess)
        }
    }

    /** Нативный поиск и извлечение прямого HD-видеопотока клипа через NewPipeExtractor. */
    fun loadClip(force: Boolean = false) {
        val track = playerState.value.current ?: return
        if (!force && (_clipState.value.streamUrl != null || _clipState.value.loading)) return
        _clipState.value = ClipUiState(loading = true)
        viewModelScope.launch {
            val fallbackId = when {
                track.id.startsWith("ytmusic:") -> track.id.removePrefix("ytmusic:")
                track.id.startsWith("ytvideo:") -> track.id.removePrefix("ytvideo:")
                else -> null
            }?.takeIf { it.length == 11 }
            val result = runCatching {
                withTimeoutOrNull(30_000L) {
                    withContext(Dispatchers.IO) {
                        NewPipeBridge.resolveVideoClip(
                            artist = track.artist,
                            title = track.title,
                            fallbackVideoId = fallbackId,
                        )
                    }
                }
            }
            _clipState.value = result.fold(
                onSuccess = { clip ->
                    if (clip != null) {
                        ClipUiState(
                            loading = false,
                            videoId = clip.videoId,
                            streamUrl = clip.streamUrl,
                            title = clip.title,
                        )
                    } else {
                        ClipUiState(loading = false, error = "Видеоклип не найден")
                    }
                },
                onFailure = { err ->
                    ClipUiState(loading = false, error = err.message ?: "Ошибка загрузки клипа")
                },
            )
        }
    }

    /** «Волна по треку» (Яндекс Музыка + Spotify Song Radio). */
    fun startTrackRadio() {
        val seed = playerState.value.current ?: return
        if (_radioLoading.value) return
        viewModelScope.launch {
            _radioLoading.value = true
            val radioTracks = runCatching {
                withContext(Dispatchers.IO) {
                    val disliked = container.preferences.dislikedIdsOnce()
                    val artist = seed.artist.trim()
                    val queries = listOfNotNull(
                        artist.takeIf { it.isNotBlank() },
                        "$artist ${seed.title}".trim().takeIf { it.isNotBlank() },
                        if (artist.isNotBlank()) "$artist similar mix" else null,
                    ).distinct()

                    val tidal = container.sources.firstOrNull { it.id == "tidal" }
                    val found = coroutineScope {
                        queries.flatMap { q ->
                            listOf(
                                async { runCatching { container.ytMusicSource.search(q, limit = 10) }.getOrDefault(emptyList()) },
                                async { runCatching { tidal?.search(q, limit = 10).orEmpty() }.getOrDefault(emptyList()) },
                            )
                        }.flatMap { it.await() }
                    }

                    val filtered = found
                        .filterNot { it.id == seed.id || it.lyricsKey == seed.lyricsKey || it.id in disliked }
                        .distinctBy { it.lyricsKey }
                        .shuffled()

                    HomeViewModel.interleaveByArtist(filtered).take(24)
                }
            }.getOrDefault(emptyList())

            _radioLoading.value = false
            if (radioTracks.isNotEmpty()) {
                controller.addAllToQueue(radioTracks)
            }
        }
    }

    /** «Не нравится» (Яндекс Музыка): скрывает трек из волн и сразу переключает дальше. */
    fun dislikeCurrentTrack() {
        val track = playerState.value.current ?: return
        viewModelScope.launch {
            container.preferences.addDislike(track.id)
            if (container.library.isFavorite(track.id)) {
                container.library.toggleFavorite(track)
            }
            if (playerState.value.hasNext) {
                controller.next()
            } else {
                controller.stop()
            }
        }
    }

    fun toggleFavorite() {
        val track = playerState.value.current ?: return
        viewModelScope.launch { container.library.toggleFavorite(track) }
    }

    fun download() {
        val track = playerState.value.current ?: return
        viewModelScope.launch { container.downloads.request(track) }
    }

    fun addToQueue(track: Track) = controller.addToQueue(track)

    fun addToPlaylist(playlistId: Long, track: Track) {
        viewModelScope.launch { container.library.addToPlaylist(playlistId, track) }
    }

    fun createPlaylistAndAdd(name: String, track: Track) {
        viewModelScope.launch {
            val id = container.library.createPlaylist(name)
            container.library.addToPlaylist(id, track)
        }
    }

    fun saveQueueAsPlaylist(name: String) {
        val queue = playerState.value.queue
        if (queue.isEmpty()) return
        viewModelScope.launch {
            val id = container.library.createPlaylist(name)
            container.library.addAllToPlaylist(id, queue)
        }
    }

    fun removeDownloadedTrack(track: Track) {
        viewModelScope.launch { container.downloads.remove(track.id) }
    }

    fun setSleepFade(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setSleepFade(enabled) }
    }

    fun setSleepShake(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setSleepShake(enabled) }
    }

    fun buildShareText(track: Track): String {
        val base = "${track.displayArtist} — ${track.title}"
        val ytId = track.id.removePrefix("ytmusic:").takeIf { track.id.startsWith("ytmusic:") && it.length == 11 }
        return if (ytId != null) "$base\nhttps://music.youtube.com/watch?v=$ytId" else base
    }
}
