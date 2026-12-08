package com.expressive.music.ui.album

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expressive.music.MusicApp
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AlbumUiState(
    val loading: Boolean = true,
    val album: Album? = null,
    val tracks: List<Track> = emptyList(),
    val error: String? = null,
)

class AlbumViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as MusicApp).container

    private val _state = MutableStateFlow(AlbumUiState())
    val state: StateFlow<AlbumUiState> = _state.asStateFlow()

    fun load(albumKey: String) {
        viewModelScope.launch {
            _state.value = AlbumUiState(loading = true)
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    // 1) Локальная медиатека (в т.ч. скачанные файлы).
                    var tracks = container.library.tracksOfAlbum(albumKey)
                    if (tracks.isEmpty()) {
                        // 2) Онлайн-источник: треки по ключу `sourceId|opaque`.
                        tracks = container.registry.albumTracks(albumKey)
                    }
                    val known = container.registry.knownAlbum(albumKey)
                        ?: container.library.albums().firstOrNull { it.key == albumKey }
                    val album = known ?: tracks.firstOrNull()?.let { first ->
                        Album(
                            key = albumKey,
                            title = first.album ?: "Альбом",
                            artist = first.displayArtist,
                            artworkUri = first.artworkUri,
                            trackCount = tracks.size,
                            year = first.year?.toIntOrNull(),
                            sourceId = first.sourceId,
                            sourceName = first.sourceName,
                        )
                    }
                    album to tracks
                }
            }
            result.fold(
                onSuccess = { (album, tracks) ->
                    _state.value = AlbumUiState(loading = false, album = album, tracks = tracks)
                },
                onFailure = { error ->
                    _state.value = AlbumUiState(loading = false, error = error.message)
                },
            )
        }
    }

    fun play(index: Int, shuffle: Boolean = false) {
        val tracks = _state.value.tracks
        if (tracks.isEmpty()) return
        container.player.playAll(tracks, index, shuffle)
    }
}
