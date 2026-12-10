package com.expressive.music.ui.artist

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expressive.music.MusicApp
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Playlist
import com.expressive.music.data.model.Track
import com.expressive.music.data.model.TrackKeys
import com.expressive.music.data.source.LocalSource
import com.expressive.music.data.source.TrackRanker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ArtistUiState(
    val artistName: String = "",
    val artworkUri: String? = null,
    val loadingLibrary: Boolean = true,
    val loadingOnline: Boolean = false,
    val offlineMode: Boolean = false,
    val libraryTracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val onlineTracks: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val error: String? = null,
) {
    val allPlayableTracks: List<Track>
        get() = (libraryTracks + onlineTracks).distinctBy { it.id }
}

class ArtistViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as MusicApp).container

    private val _state = MutableStateFlow(ArtistUiState())
    val state: StateFlow<ArtistUiState> = _state.asStateFlow()

    val favoriteIds = container.library.favoriteIds()

    init {
        viewModelScope.launch {
            container.library.playlists().collect { list ->
                _state.value = _state.value.copy(playlists = list)
            }
        }
    }

    fun load(artistName: String, refresh: Boolean = false) {
        val cleanName = artistName.trim()
        if (cleanName.isBlank()) return
        if (!refresh && _state.value.artistName == cleanName && !_state.value.loadingLibrary) return

        viewModelScope.launch {
            val offline = container.preferences.isOfflineMode()
            _state.value = _state.value.copy(
                artistName = cleanName,
                loadingLibrary = true,
                loadingOnline = !offline,
                offlineMode = offline,
                error = null,
            )

            val normTarget = TrackKeys.normalize(cleanName)
            val libTracks = runCatching {
                withContext(Dispatchers.IO) {
                    container.library.allTracks().filter {
                        TrackKeys.normalize(it.artist) == normTarget
                    }
                }
            }.getOrDefault(emptyList())

            val albums = LocalSource.buildAlbums(libTracks)
            val initialArt = libTracks.firstNotNullOfOrNull { it.artworkUri }

            _state.value = _state.value.copy(
                loadingLibrary = false,
                libraryTracks = libTracks,
                albums = albums,
                artworkUri = initialArt,
            )

            if (offline) return@launch

            val onlineData = runCatching {
                withContext(Dispatchers.IO) {
                    val libKeys = libTracks.map { it.lyricsKey }.toSet()

                    // Раньше здесь были только YouTube и несуществующий sourceId
                    // "tidal". Теперь берём все доступные источники, включая
                    // Яндекс Музыку и Monochrome, и отдельно их альбомы.
                    val groups = container.registry.search(
                        query = cleanName,
                        limit = 25,
                        timeoutMs = 12_000,
                    )
                    val combined = groups
                        .flatMap { it.tracks }
                        .filter { track ->
                            val normArtist = TrackKeys.normalize(track.artist)
                            normArtist.contains(normTarget) || normTarget.contains(normArtist) ||
                                TrackKeys.normalize(track.title).contains(normTarget)
                        }
                        .distinctBy { it.lyricsKey }
                        .filterNot { it.lyricsKey in libKeys }

                    val onlineAlbums = try {
                        container.registry.searchAlbums(
                            query = cleanName,
                            limit = 12,
                            timeoutMs = 8_000,
                        )
                    } catch (_: Exception) {
                        emptyList()
                    }.filter { album ->
                        val normAlbumArtist = TrackKeys.normalize(album.artist)
                        normAlbumArtist.contains(normTarget) || normTarget.contains(normAlbumArtist) ||
                            TrackKeys.normalize(album.title).contains(normTarget)
                    }

                    TrackRanker.rank(combined, cleanName).take(24) to onlineAlbums
                }
            }.getOrDefault(emptyList<Track>() to emptyList())

            val online = onlineData.first
            val mergedAlbums = (albums + onlineData.second).distinctBy { it.key }
            _state.value = _state.value.copy(
                loadingOnline = false,
                albums = mergedAlbums,
                onlineTracks = online,
                artworkUri = _state.value.artworkUri
                    ?: online.firstNotNullOfOrNull { it.artworkUri }
                    ?: mergedAlbums.firstNotNullOfOrNull { it.artworkUri },
            )
        }
    }

    fun refresh(artistName: String) {
        load(artistName, refresh = true)
    }

    fun playAll(tracks: List<Track>, index: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        container.player.playAll(tracks, index, shuffle)
    }

    fun playNext(track: Track) = container.player.playNext(track)

    fun addToQueue(track: Track) = container.player.addToQueue(track)

    fun toggleFavorite(track: Track) {
        viewModelScope.launch { container.library.toggleFavorite(track) }
    }

    fun download(track: Track) {
        viewModelScope.launch { container.downloads.request(track) }
    }

    fun createPlaylistAndAdd(name: String, track: Track) {
        viewModelScope.launch {
            val id = container.library.createPlaylist(name)
            container.library.addToPlaylist(id, track)
        }
    }

    fun addToPlaylist(playlistId: Long, track: Track) {
        viewModelScope.launch { container.library.addToPlaylist(playlistId, track) }
    }
}
