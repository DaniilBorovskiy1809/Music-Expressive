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

class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as MusicApp).container

    val playerState: StateFlow<PlayerUiState> = container.player.state
    val controller: PlayerController get() = container.player

    private val _lyricsState = MutableStateFlow(LyricsUiState())
    val lyricsState: StateFlow<LyricsUiState> = _lyricsState.asStateFlow()

    private val _favoriteIds = MutableStateFlow<Set<String>>(emptySet())
    val favoriteIds: StateFlow<Set<String>> = _favoriteIds.asStateFlow()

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

    fun toggleFavorite() {
        val track = playerState.value.current ?: return
        viewModelScope.launch { container.library.toggleFavorite(track) }
    }

    fun download() {
        val track = playerState.value.current ?: return
        viewModelScope.launch { container.downloads.enqueue(track) }
    }

    fun addToQueue(track: Track) = controller.addToQueue(track)
}
