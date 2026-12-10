package com.expressive.music.ui.search

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expressive.music.MusicApp
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.SearchGroup
import com.expressive.music.data.model.Track
import com.expressive.music.data.source.NewPipeBridge
import com.expressive.music.data.source.SearchDiagnostics
import com.expressive.music.util.looksLikeUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SearchState(
    val query: String = "",
    val sourceFilter: String? = null,
    val groups: List<SearchGroup> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val loading: Boolean = false,
    val isUrlMode: Boolean = false,
    val error: String? = null,
) {
    val isEmpty: Boolean
        get() = !loading && albums.isEmpty() && artists.isEmpty() &&
            groups.all { it.tracks.isEmpty() } && error == null
}

class SearchViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as MusicApp).container

    private val _state = MutableStateFlow(SearchState())
    val state: StateFlow<SearchState> = _state.asStateFlow()

    private val _history = MutableStateFlow<List<String>>(emptyList())
    val history: StateFlow<List<String>> = _history.asStateFlow()

    val diagnostics: StateFlow<List<SearchDiagnostics.Entry>> = SearchDiagnostics.entries

    private var searchJob: Job? = null
    private var defaultSourceApplied = false

    init {
        viewModelScope.launch {
            container.history.observe().collect { rows ->
                _history.value = rows.map { it.query }
            }
        }
        viewModelScope.launch {
            // ссылка, открытая из браузера или другого приложения
            container.pendingExternalUrl.filterNotNull().collect { url ->
                container.pendingExternalUrl.value = null
                onQueryChange(url)
                submitSearch()
            }
        }
        // Источник по умолчанию применяется один раз при открытии поиска.
        viewModelScope.launch {
            container.preferences.defaultSearchSource.collect { sourceId ->
                if (defaultSourceApplied) return@collect
                defaultSourceApplied = true
                if (_state.value.query.isNotBlank() || _state.value.sourceFilter != null) return@collect
                val normalized = normalizeSourceFilter(sourceId)
                if (normalized != null) {
                    _state.value = _state.value.copy(sourceFilter = normalized)
                }
            }
        }
    }

    /** Обновляет только текст. Поиск запускается по Enter / кнопке поиска. */
    fun onQueryChange(query: String) {
        searchJob?.cancel()
        val blank = query.isBlank()
        _state.value = _state.value.copy(
            query = query,
            error = null,
            loading = false,
            isUrlMode = looksLikeUrl(query),
            groups = if (blank) emptyList() else _state.value.groups,
            albums = if (blank) emptyList() else _state.value.albums,
            artists = if (blank) emptyList() else _state.value.artists,
        )
    }

    /** Запускает поиск. Вызывается по Enter, из истории и при обновлении свайпом. */
    fun submitSearch() {
        val query = _state.value.query.trim()
        searchJob?.cancel()
        if (query.isBlank()) {
            _state.value = _state.value.copy(
                groups = emptyList(),
                albums = emptyList(),
                artists = emptyList(),
                loading = false,
                error = null,
            )
            return
        }
        if (query.length < 2 && !looksLikeUrl(query)) {
            _state.value = _state.value.copy(loading = false)
            return
        }
        searchJob = viewModelScope.launch { performSearch(query) }
    }

    fun refresh() {
        if (_state.value.query.trim().isNotBlank()) submitSearch()
    }

    fun setSourceFilter(sourceId: String?) {
        _state.value = _state.value.copy(sourceFilter = sourceId)
        val query = _state.value.query
        if (query.isNotBlank()) {
            searchJob?.cancel()
            searchJob = viewModelScope.launch { performSearch(query.trim()) }
        }
    }

    fun useHistoryItem(query: String) {
        _state.value = _state.value.copy(query = query)
        submitSearch()
    }

    private fun normalizeSourceFilter(sourceId: String?): String? {
        if (sourceId.isNullOrBlank() || sourceId == "all") return null
        if (sourceId == "video") return sourceId
        return sourceId.takeIf { id -> container.registry.enabled.any { it.id == id } }
    }

    fun clearHistory() {
        viewModelScope.launch { container.history.clear() }
    }

    private suspend fun performSearch(query: String) {
        _state.value = _state.value.copy(
            loading = true,
            error = null,
            isUrlMode = looksLikeUrl(query),
            artists = emptyList(),
        )
        viewModelScope.launch { container.history.push(query) }

        val offline = container.preferences.isOfflineMode()
        val filter = if (offline) {
            "local"
        } else {
            normalizeSourceFilter(_state.value.sourceFilter).also { normalized ->
                if (normalized != _state.value.sourceFilter) {
                    _state.value = _state.value.copy(sourceFilter = normalized)
                }
            }
        }
        val urlMode = !offline && looksLikeUrl(query)
        val videoMode = !offline && !urlMode && filter == "video"
        SearchDiagnostics.clear()
        SearchDiagnostics.record(
            sourceId = "registry",
            sourceTitle = "Поиск",
            stage = "query",
            status = if (urlMode) "url" else "start",
            message = "query=${query.take(120)}; filter=${filter ?: "all"}",
        )

        // Сначала показываем треки. Поиск альбомов — отдельный best-effort этап:
        // медленный/недоступный источник альбомов больше не блокирует весь поиск.
        val groupsResult = try {
            Result.success(
                withContext(Dispatchers.IO) {
                    if (urlMode) {
                        container.registry.resolveUrl(query)
                    } else if (videoMode) {
                        listOf(
                            SearchGroup(
                                sourceId = "youtube_video",
                                sourceTitle = "Видео YouTube",
                                tracks = NewPipeBridge.searchYouTubeVideos(query, limit = 25),
                            ),
                        )
                    } else {
                        container.registry.search(
                            query = query,
                            sourceId = filter,
                            limit = 25,
                            timeoutMs = 12_000,
                        )
                    }
                },
            )
        } catch (e: CancellationException) {
            // Новый запрос отменил старый — не превращаем это в ошибку поиска.
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

        if (_state.value.query.trim() != query) return

        groupsResult.fold(
            onSuccess = { groups ->
                _state.value = _state.value.copy(
                    loading = false,
                    groups = groups,
                    albums = emptyList(),
                    artists = emptyList(),
                    error = null,
                )
            },
            onFailure = { error ->
                _state.value = _state.value.copy(
                    loading = false,
                    groups = emptyList(),
                    albums = emptyList(),
                    artists = emptyList(),
                    error = error.message ?: "Ошибка источника",
                )
                return
            },
        )

        if (urlMode || videoMode) return

        // Альбомы и исполнители грузим параллельно и не блокируем уже
        // показанные треки. Каждый этап — best-effort.
        val extras = try {
            withContext(Dispatchers.IO) {
                coroutineScope {
                    val albums = async {
                        try {
                            container.registry.searchAlbums(
                                query = query,
                                sourceId = filter,
                                limit = 12,
                                timeoutMs = 8_000,
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }
                    val artists = async {
                        try {
                            container.registry.searchArtists(
                                query = query,
                                sourceId = filter,
                                limit = 10,
                                timeoutMs = 8_000,
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }
                    albums.await() to artists.await()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList<Album>() to emptyList<Artist>()
        }
        if (_state.value.query.trim() == query) {
            _state.value = _state.value.copy(
                albums = extras.first,
                artists = extras.second,
            )
        }
    }

    fun play(tracks: List<Track>, index: Int) {
        if (tracks.isEmpty()) return
        container.player.playAll(tracks, index)
    }

    fun playGroups(groups: List<SearchGroup>, groupIndex: Int, trackIndex: Int) {
        val tracks = groups.getOrNull(groupIndex)?.tracks ?: return
        if (tracks.isEmpty()) return
        container.player.playAll(tracks, trackIndex)
    }

    private val _favoriteIds = MutableStateFlow<Set<String>>(emptySet())
    val favoriteIds: StateFlow<Set<String>> = _favoriteIds.asStateFlow()

    fun loadFavorites() {
        viewModelScope.launch {
            container.library.favoriteIds().collect { _favoriteIds.value = it }
        }
    }

    val playlists = container.library.playlists()

    fun toggleFavorite(track: Track) {
        viewModelScope.launch { container.library.toggleFavorite(track) }
    }

    fun download(track: Track) {
        viewModelScope.launch { container.downloads.request(track) }
    }

    fun playNext(track: Track) = container.player.playNext(track)

    fun addToQueue(track: Track) = container.player.addToQueue(track)

    fun addToPlaylist(playlistId: Long, track: Track) {
        viewModelScope.launch { container.library.addToPlaylist(playlistId, track) }
    }

    fun createPlaylistAndAdd(name: String, track: Track) {
        viewModelScope.launch {
            val id = container.library.createPlaylist(name)
            container.library.addToPlaylist(id, track)
        }
    }

    fun sources() = container.registry.enabled
}
