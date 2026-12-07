package com.expressive.music.ui.player

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expressive.music.MusicApp
import com.expressive.music.data.db.DownloadEntity
import com.expressive.music.data.model.Lyrics
import com.expressive.music.data.model.Track
import com.expressive.music.playback.PlayerController
import com.expressive.music.playback.PlayerUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class LyricsUiState(
    val loading: Boolean = false,
    val lyrics: Lyrics? = null,
    val saved: Boolean = false,
    val error: String? = null,
)

data class ClipUiState(
    val loading: Boolean = false,
    val videoId: String? = null,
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

    val playlists = container.library.playlists()

    private val _downloadedIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadedIds: StateFlow<Set<String>> = _downloadedIds.asStateFlow()

    init {
        viewModelScope.launch {
            container.library.favoriteIds().collect { _favoriteIds.value = it }
        }
        viewModelScope.launch {
            container.downloads.observe().collect { rows ->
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

    fun loadClip(force: Boolean = false) {
        val track = playerState.value.current ?: return
        if (!force && (_clipState.value.videoId != null || _clipState.value.loading)) return
        _clipState.value = ClipUiState(loading = true)
        viewModelScope.launch {
            val foundId = runCatching {
                withContext(Dispatchers.IO) {
                    container.ytMusicSource.findVideoClipId(track.artist, track.title)
                        ?: track.id.removePrefix("ytmusic:").takeIf { track.id.startsWith("ytmusic:") && it.length == 11 }
                }
            }
            _clipState.value = foundId.fold(
                onSuccess = { id ->
                    if (id != null) ClipUiState(loading = false, videoId = id)
                    else ClipUiState(loading = false, error = "Клип на YouTube не найден")
                },
                onFailure = { err ->
                    ClipUiState(loading = false, error = err.message ?: "Ошибка поиска клипа")
                },
            )
        }
    }

    fun toggleFavorite() {
        val track = playerState.value.current ?: return
        viewModelScope.launch { container.library.toggleFavorite(track) }
    }

    fun download() {
        val track = playerState.value.current ?: return
        viewModelScope.launch { container.downloads.enqueue(track) }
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
}
