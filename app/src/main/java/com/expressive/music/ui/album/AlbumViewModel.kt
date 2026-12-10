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
    val refreshing: Boolean = false,
    val album: Album? = null,
    val tracks: List<Track> = emptyList(),
    val error: String? = null,
)

class AlbumViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as MusicApp).container

    private val _state = MutableStateFlow(AlbumUiState())
    val state: StateFlow<AlbumUiState> = _state.asStateFlow()

    fun load(albumKey: String, refresh: Boolean = false) {
        viewModelScope.launch {
            _state.value = _state.value.copy(
                loading = !refresh && _state.value.album == null,
                refreshing = refresh,
                error = null,
            )
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    // Локальные ключи (файлы устройства и синтетические альбомы)
                    // обслуживаются только медиатекой. Для онлайн-альбомов сохранённый
                    // или скачанный один трек не должен скрывать остальные треки релиза.
                    val onlineAlbum = albumKey.contains('|')
                    val localTracks = container.library.tracksOfAlbum(albumKey)
                    val knownOnline = container.registry.knownAlbum(albumKey)
                    val knownOnlineCount = knownOnline?.trackCount ?: 0
                    // Для синглов (count = 1) список всегда сверяем с источником:
                    // один сохранённый трек не доказывает, что релиз скачан целиком.
                    val localComplete = onlineAlbum &&
                        localTracks.isNotEmpty() &&
                        knownOnlineCount > 1 &&
                        localTracks.size >= knownOnlineCount

                    val tracks = if (!onlineAlbum || localComplete) {
                        localTracks
                    } else {
                        // Онлайн-список — основа. Для уже сохранённых/скачанных
                        // треков подставляем локальную копию с тем же id.
                        val onlineTracks = container.registry.albumTracks(albumKey)
                        if (onlineTracks.isEmpty()) {
                            localTracks
                        } else {
                            val localById = localTracks.associateBy { it.id }
                            onlineTracks.map { track -> localById[track.id] ?: track }
                        }
                    }
                    val known = knownOnline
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
                    _state.value = AlbumUiState(
                        loading = false,
                        refreshing = false,
                        album = album,
                        tracks = tracks,
                    )
                },
                onFailure = { error ->
                    _state.value = _state.value.copy(
                        loading = false,
                        refreshing = false,
                        error = error.message,
                    )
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
