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
    val artistKey: String = "",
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

private data class ArtistOnlineData(
    val tracks: List<Track>,
    val albums: List<Album>,
    val artworkUri: String?,
    val resolvedName: String?,
)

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

    fun load(artistName: String, artistKey: String = "", refresh: Boolean = false) {
        val cleanName = artistName.trim()
        val cleanKey = artistKey.trim()
        if (cleanName.isBlank() && cleanKey.isBlank()) return
        if (!refresh &&
            _state.value.artistName == cleanName &&
            _state.value.artistKey == cleanKey &&
            !_state.value.loadingLibrary
        ) {
            return
        }

        val separator = cleanKey.indexOf('|')
        val sourceId = if (separator > 0) cleanKey.substring(0, separator) else null
        val sourceArtistId = if (separator > 0 && separator < cleanKey.lastIndex) {
            cleanKey.substring(separator + 1).takeUnless { it.startsWith("name:") }
        } else {
            null
        }
        val displayName = cleanName.ifBlank {
            sourceArtistId?.takeIf { !it.startsWith("name:") }.orEmpty()
        }
        if (displayName.isBlank()) return

        viewModelScope.launch {
            val offline = container.preferences.isOfflineMode()
            _state.value = _state.value.copy(
                artistName = displayName,
                artistKey = cleanKey,
                loadingLibrary = true,
                loadingOnline = !offline,
                offlineMode = offline,
                error = null,
            )

            val normTarget = TrackKeys.normalize(displayName)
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

                    // Сначала пробуем родной API конкретного источника. Только
                    // мультипоиск (без sourceId) собирает результаты со всех
                    // источников; переход из альбома/плеера всегда адресный.
                    val catalog = if (sourceArtistId != null) {
                        runCatching { container.registry.artistCatalog(cleanKey) }.getOrNull()
                    } else {
                        null
                    }
                    if (catalog != null) {
                        val directTracks = catalog.tracks
                            .distinctBy { it.lyricsKey }
                            .filterNot { it.lyricsKey in libKeys }
                        return@withContext ArtistOnlineData(
                            tracks = directTracks,
                            albums = catalog.albums,
                            artworkUri = catalog.artworkUri,
                            resolvedName = catalog.name,
                        )
                    }

                    val groups = container.registry.search(
                        query = displayName,
                        sourceId = sourceId,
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
                            query = displayName,
                            sourceId = sourceId,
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

                    ArtistOnlineData(
                        tracks = TrackRanker.rank(combined, displayName).take(24),
                        albums = onlineAlbums,
                        artworkUri = null,
                        resolvedName = null,
                    )
                }
            }.getOrNull()

            val online = onlineData?.tracks.orEmpty()
            val mergedAlbums = (albums + onlineData?.albums.orEmpty()).distinctBy { it.key }
            val finalName = onlineData?.resolvedName?.takeIf { it.isNotBlank() } ?: displayName
            _state.value = _state.value.copy(
                artistName = finalName,
                loadingOnline = false,
                albums = mergedAlbums,
                onlineTracks = online,
                artworkUri = _state.value.artworkUri
                    ?: onlineData?.artworkUri
                    ?: online.firstNotNullOfOrNull { it.artworkUri }
                    ?: mergedAlbums.firstNotNullOfOrNull { it.artworkUri },
            )
        }
    }

    fun refresh(artistName: String, artistKey: String = "") {
        load(artistName, artistKey, refresh = true)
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
