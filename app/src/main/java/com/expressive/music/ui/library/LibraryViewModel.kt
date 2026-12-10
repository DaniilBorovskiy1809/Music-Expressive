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
import com.expressive.music.data.model.TrackKeys
import com.expressive.music.data.source.YandexRemotePlaylist
import com.expressive.music.data.source.YandexSession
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
    YANDEX("Яндекс"),
}

data class LibraryState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val permissionNeeded: Boolean = false,
    val tab: LibraryTab = LibraryTab.TRACKS,
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val downloads: List<DownloadEntity> = emptyList(),
    val yandexPlaylists: List<YandexRemotePlaylist> = emptyList(),
    val yandexLoading: Boolean = false,
    val yandexError: String? = null,
    val error: String? = null,
) {
    fun tracksOf(artist: Artist): List<Track> {
        val norm = TrackKeys.normalize(artist.name)
        return tracks.filter { TrackKeys.normalize(it.artist) == norm }
    }
}

class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as MusicApp).container

    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            container.downloads.observe().collect { rows ->
                val hadDone = _state.value.downloads.count { it.status == DownloadEntity.STATUS_DONE }
                val nowDone = rows.count { it.status == DownloadEntity.STATUS_DONE }
                _state.value = _state.value.copy(downloads = rows)
                if (nowDone != hadDone) refresh()
            }
        }
        viewModelScope.launch {
            container.library.playlists().collect { rows ->
                _state.value = _state.value.copy(playlists = rows)
            }
        }
        viewModelScope.launch {
            container.database.savedTracks().observeAll().collect {
                refresh()
            }
        }
        viewModelScope.launch {
            container.preferences.yandexToken.collect { token ->
                if (token.isNullOrBlank()) {
                    _state.value = _state.value.copy(
                        yandexPlaylists = emptyList(),
                        yandexLoading = false,
                        yandexError = null,
                    )
                } else {
                    refreshYandexPlaylists()
                }
            }
        }
        refresh()
    }

    fun setTab(tab: LibraryTab) {
        _state.value = _state.value.copy(tab = tab)
    }

    fun refresh() {
        viewModelScope.launch {
            runCatching { container.preferences.localFoldersOnce() }
            val localEnabled = runCatching {
                container.preferences.showLocalDeviceMusicOnce()
            }.getOrDefault(container.preferences.showLocalDeviceMusicCached)
            val foldersOnly = container.preferences.localFoldersOnlyCached
            val missingPermission = !foldersOnly && localEnabled &&
                !container.localSource.hasPermission() && !container.localSource.hasFolders()
            _state.value = _state.value.copy(
                loading = _state.value.tracks.isEmpty() && _state.value.albums.isEmpty(),
                refreshing = true,
                error = null,
            )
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
                        refreshing = false,
                        permissionNeeded = missingPermission && fresh.tracks.isEmpty(),
                        tracks = fresh.tracks,
                        albums = fresh.albums,
                        artists = fresh.artists,
                        error = null,
                    )
                },
                onFailure = { error ->
                    _state.value = _state.value.copy(
                        loading = false,
                        refreshing = false,
                        permissionNeeded = missingPermission,
                        error = error.message ?: "Ошибка загрузки библиотеки",
                    )
                },
            )
        }
    }

    /** Свайп-обновление: библиотека + удалённые плейлисты Яндекса. */
    fun pullRefresh() {
        refresh()
        if (isYandexConnected()) refreshYandexPlaylists()
    }

    fun play(tracks: List<Track>, index: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        container.player.playAll(tracks, index, shuffle)
    }

    fun toggleFavorite(track: Track) {
        viewModelScope.launch { container.library.toggleFavorite(track) }
    }

    fun download(track: Track) {
        viewModelScope.launch { container.downloads.request(track) }
    }

    fun removeDownload(trackId: String) {
        viewModelScope.launch { container.downloads.remove(trackId) }
    }

    fun cancelDownload(trackId: String) {
        viewModelScope.launch { container.downloads.cancel(trackId) }
    }

    fun playNext(track: Track) = container.player.playNext(track)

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

    fun removeFromLibrary(track: Track) {
        if (track.id.startsWith("local:")) return
        viewModelScope.launch {
            runCatching {
                if (container.downloads.statusOf(track.id) != null) {
                    container.downloads.remove(track.id, removeFromLibrary = true)
                } else {
                    container.library.removeFromLibrary(track.id)
                }
            }
            refresh()
        }
    }

    fun refreshYandexPlaylists() {
        if (!container.yandexPlaylists.isConnected) {
            _state.value = _state.value.copy(yandexPlaylists = emptyList(), yandexLoading = false)
            return
        }
        viewModelScope.launch {
            _state.value = _state.value.copy(yandexLoading = true, yandexError = null)
            runCatching { withContext(Dispatchers.IO) { container.yandexPlaylists.playlists() } }
                .fold(
                    onSuccess = { rows ->
                        _state.value = _state.value.copy(
                            yandexLoading = false,
                            yandexPlaylists = rows,
                            yandexError = null,
                        )
                    },
                    onFailure = { error ->
                        _state.value = _state.value.copy(
                            yandexLoading = false,
                            yandexError = error.message ?: "Не удалось загрузить плейлисты Яндекса",
                        )
                    },
                )
        }
    }

    fun createYandexPlaylist(name: String, onCreated: (YandexRemotePlaylist) -> Unit) {
        viewModelScope.launch {
            val created = runCatching {
                withContext(Dispatchers.IO) { container.yandexPlaylists.create(name) }
            }.getOrNull()
            if (created != null) {
                refreshYandexPlaylists()
                onCreated(created)
            } else {
                _state.value = _state.value.copy(yandexError = "Не удалось создать плейлист Яндекса")
            }
        }
    }

    fun renameYandexPlaylist(playlist: YandexRemotePlaylist, name: String) {
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { container.yandexPlaylists.rename(playlist, name) }
            }
            if (result.isFailure) {
                _state.value = _state.value.copy(
                    yandexError = result.exceptionOrNull()?.message
                        ?: "Не удалось переименовать плейлист",
                )
            }
            refreshYandexPlaylists()
        }
    }

    fun deleteYandexPlaylist(playlist: YandexRemotePlaylist) {
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) { container.yandexPlaylists.delete(playlist) }
            }
            if (result.isFailure) {
                _state.value = _state.value.copy(
                    yandexError = result.exceptionOrNull()?.message
                        ?: "Не удалось удалить плейлист",
                )
            }
            refreshYandexPlaylists()
        }
    }

    fun isYandexConnected(): Boolean = !YandexSession.token.isNullOrBlank()

    fun favoritesFlow() = container.library.favoriteIds()
}
