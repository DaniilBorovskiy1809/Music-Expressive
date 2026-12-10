package com.expressive.music.ui.playlist

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expressive.music.MusicApp
import com.expressive.music.data.model.Track
import com.expressive.music.di.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PlaylistUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val name: String = "",
    val tracks: List<Track> = emptyList(),
    val artworkUri: String? = null,
)

class PlaylistViewModel(application: Application) : AndroidViewModel(application) {

    private val container: AppContainer = (application as MusicApp).container

    private val _state = MutableStateFlow(PlaylistUiState())
    val state: StateFlow<PlaylistUiState> = _state.asStateFlow()

    private var playlistId: Long = -1L

    fun load(id: Long) {
        if (playlistId == id && _state.value.name.isNotEmpty()) return
        playlistId = id
        viewModelScope.launch {
            val playlist = container.library.playlistOnce(id)
            _state.value = _state.value.copy(
                name = playlist?.name ?: "Плейлист",
                artworkUri = playlist?.artworkUri,
            )
        }
        viewModelScope.launch {
            container.library.playlistTracks(id).collect { tracks ->
                _state.value = _state.value.copy(loading = false, refreshing = false, tracks = tracks)
            }
        }
    }

    /** Свайп-обновление: перечитывает метаданные и ждёт свежий поток треков. */
    fun refresh() {
        val id = playlistId
        if (id <= 0L || _state.value.refreshing) return
        viewModelScope.launch {
            _state.value = _state.value.copy(refreshing = true)
            val playlist = runCatching { container.library.playlistOnce(id) }.getOrNull()
            _state.value = _state.value.copy(
                name = playlist?.name ?: _state.value.name,
                artworkUri = playlist?.artworkUri ?: _state.value.artworkUri,
                refreshing = false,
            )
        }
    }

    fun play(index: Int, shuffle: Boolean = false) {
        val tracks = _state.value.tracks
        if (tracks.isEmpty()) return
        container.player.playAll(tracks, index, shuffle)
    }

    fun removeFromPlaylist(track: Track) {
        viewModelScope.launch {
            container.library.removeTrackFromPlaylist(playlistId, track.id)
        }
    }

    fun deletePlaylist(onDeleted: () -> Unit) {
        viewModelScope.launch {
            container.library.deletePlaylist(playlistId)
            onDeleted()
        }
    }

    fun rename(name: String) {
        viewModelScope.launch { container.library.renamePlaylist(playlistId, name) }
    }
}
