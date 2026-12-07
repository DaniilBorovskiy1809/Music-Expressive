package com.expressive.music.ui.library

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expressive.music.MusicApp
import com.expressive.music.data.db.DownloadEntity
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.Playlist
import com.expressive.music.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class LibraryTab(val title: String) {
    TRACKS("Треки"),
    ALBUMS("Альбомы"),
    ARTISTS("Артисты"),
    PLAYLISTS("Плейлисты"),
    DOWNLOADS("Загрузки"),
}

data class LibraryState(
    val loading: Boolean = true,
    val permissionNeeded: Boolean = false,
    val tab: LibraryTab = LibraryTab.TRACKS,
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val downloads: List<DownloadEntity> = emptyList(),
    val error: String? = null,
) {
    fun tracksOf(artist: Artist): List<Track> = tracks.filter { it.artist == artist.name }
}

class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as MusicApp).container

    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            container.downloads.observe().collect { rows ->
                _state.value = _state.value.copy(downloads = rows)
            }
        }
        viewModelScope.launch {
            container.library.playlists().collect { rows ->
                _state.value = _state.value.copy(playlists = rows)
            }
        }
        refresh()
    }

    fun setTab(tab: LibraryTab) {
        _state.value = _state.value.copy(tab = tab)
    }

    fun refresh() {
        viewModelScope.launch {
            val permissionNeeded = !container.localSource.isAvailable
            if (permissionNeeded) {
                _state.value = _state.value.copy(loading = false, permissionNeeded = true, tracks = emptyList(), albums = emptyList(), artists = emptyList())
                return@launch
            }
            _state.value = _state.value.copy(loading = true, permissionNeeded = false, error = null)
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val tracks = container.library.allTracks()
                    LibraryState(
                        loading = false,
                        tracks = tracks,
                        albums = container.library.albums(),
                        artists = container.library.artists(),
                    )
                }
            }
            result.fold(
                onSuccess = { fresh ->
                    _state.value = _state.value.copy(
                        loading = false,
                        tracks = fresh.tracks,
                        albums = fresh.albums,
                        artists = fresh.artists,
                        error = null,
                    )
                },
                onFailure = { error ->
                    _state.value = _state.value.copy(
                        loading = false,
                        error = error.message ?: "Ошибка загрузки библиотеки",
                    )
                },
            )
        }
    }

    fun play(tracks: List<Track>, index: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        container.player.playAll(tracks, index, shuffle)
    }

    fun toggleFavorite(track: Track) {
        viewModelScope.launch { container.library.toggleFavorite(track) }
    }

    fun download(track: Track) {
        viewModelScope.launch { container.downloads.enqueue(track) }
    }

    fun removeDownload(trackId: String) {
        viewModelScope.launch { container.downloads.remove(trackId) }
    }

    fun cancelDownload(trackId: String) = container.downloads.cancel(trackId)

    fun addToQueue(track: Track) = container.player.addToQueue(track)

    fun createPlaylist(name: String, onCreated: (Long) -> Unit) {
        viewModelScope.launch {
            val id = container.library.createPlaylist(name)
            onCreated(id)
        }
    }

    fun renamePlaylist(id: Long, name: String) {
        viewModelScope.launch { container.library.renamePlaylist(id, name) }
    }

    fun deletePlaylist(id: Long) {
        viewModelScope.launch { container.library.deletePlaylist(id) }
    }

    fun addToPlaylist(playlistId: Long, track: Track) {
        viewModelScope.launch { container.library.addToPlaylist(playlistId, track) }
    }

    fun favoritesFlow() = container.library.favoriteIds()
}
