package com.expressive.music.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expressive.music.BuildConfig
import com.expressive.music.MusicApp
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Track
import com.expressive.music.data.update.AppUpdater
import com.expressive.music.data.update.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class WaveMood(
    val label: String,
    val subtitle: String,
    val query: String,
    val accentHex: Long,
    val secondaryHex: Long,
) {
    DEFAULT(
        label = "Моя волна",
        subtitle = "Подстраивается под ваш вкус",
        query = "indie electronic pop",
        accentHex = 0xFFFFCC00,
        secondaryHex = 0xFFFF5E3A,
    ),
    ENERGETIC(
        label = "Бодрое",
        subtitle = "Энергия и драйв",
        query = "upbeat dance rock workout",
        accentHex = 0xFFFF4D6D,
        secondaryHex = 0xFFFF9E00,
    ),
    CHILL(
        label = "Спокойное",
        subtitle = "Мягкий ритм и уют",
        query = "lofi chillout ambient",
        accentHex = 0xFF31E08B,
        secondaryHex = 0xFF00B4D8,
    ),
    FOCUS(
        label = "Для работы",
        subtitle = "Без лишних слов",
        query = "instrumental synthwave focus",
        accentHex = 0xFF7B61FF,
        secondaryHex = 0xFF00D2FF,
    ),
    NIGHT(
        label = "Ночь",
        subtitle = "Ночной город и неон",
        query = "night drive dream pop retrowave",
        accentHex = 0xFF4CC9F0,
        secondaryHex = 0xFF4361EE,
    ),
    DISCOVERY(
        label = "Незнакомое",
        subtitle = "Новые имена и открытия",
        query = "alternative indie acoustic",
        accentHex = 0xFFFF6B35,
        secondaryHex = 0xFF9B5DE5,
    ),
}

data class HomeState(
    val loading: Boolean = true,
    val offlineMode: Boolean = false,
    val waveMood: WaveMood = WaveMood.DEFAULT,
    val waveLoading: Boolean = false,
    val waveTracks: List<Track> = emptyList(),
    val dailyMix: List<Track> = emptyList(),
    val lastPlayed: Track? = null,
    val recent: List<Track> = emptyList(),
    val favorites: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val hasLocalMusic: Boolean = false,
    val availableUpdate: UpdateInfo? = null,
    val updateProgress: Float? = null,
    val error: String? = null,
)

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as MusicApp).container

    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            container.preferences.offlineMode.collect { offline ->
                _state.value = _state.value.copy(offlineMode = offline)
            }
        }
        refresh()
        checkForUpdates()
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            if (container.preferences.isOfflineMode()) return@launch
            val update = AppUpdater.checkLatest(BuildConfig.VERSION_NAME)
            if (update != null) {
                _state.value = _state.value.copy(availableUpdate = update)
            }
        }
    }

    fun installUpdate() {
        val update = _state.value.availableUpdate ?: return
        if (_state.value.updateProgress != null) return
        viewModelScope.launch {
            _state.value = _state.value.copy(updateProgress = 0.05f)
            val ok = AppUpdater.downloadAndInstall(
                context = getApplication(),
                apkUrl = update.downloadUrl,
                onProgress = { p -> _state.value = _state.value.copy(updateProgress = p) },
            )
            _state.value = _state.value.copy(
                updateProgress = null,
                error = if (!ok) "Не удалось скачать обновление" else null,
            )
        }
    }

    fun toggleOfflineMode() {
        viewModelScope.launch {
            container.preferences.setOfflineMode(!_state.value.offlineMode)
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val lastPlayed = container.preferences.lastPlayedOnce()
                    val recent = container.library.recent(16)
                    val favorites = container.library.favorites().first().take(16)
                    val albums = container.library.albums().take(16)
                    val localAll = container.localSource.all(40)
                    val enrichedRecent = container.library.enrich(recent)

                    val dailyMix = buildList {
                        addAll(favorites)
                        addAll(enrichedRecent)
                        addAll(localAll)
                    }.distinctBy { it.id }.shuffled().take(20)

                    _state.value.copy(
                        loading = false,
                        dailyMix = dailyMix,
                        lastPlayed = lastPlayed,
                        recent = enrichedRecent,
                        favorites = favorites,
                        albums = albums,
                        hasLocalMusic = localAll.isNotEmpty(),
                    )
                }
            }
            _state.value = result.getOrElse {
                _state.value.copy(loading = false, error = it.message ?: "Не удалось загрузить данные")
            }
        }
    }

    fun selectMood(mood: WaveMood) {
        if (_state.value.waveMood == mood) return
        _state.value = _state.value.copy(waveMood = mood)
    }

    /** Запускает «Мою волну» в стиле Яндекс Музыки: смешивает библиотеку и онлайн-открытия по настроению. */
    fun startMyWave(mood: WaveMood = _state.value.waveMood) {
        viewModelScope.launch {
            _state.value = _state.value.copy(waveMood = mood, waveLoading = true, error = null)
            val tracks = runCatching {
                withContext(Dispatchers.IO) {
                    val current = _state.value
                    val localPool = buildList {
                        addAll(current.favorites.filter { it.isLocal })
                        addAll(current.recent.filter { it.isLocal })
                        addAll(container.localSource.all(60))
                    }.distinctBy { it.id }.shuffled()

                    if (current.offlineMode) {
                        return@withContext localPool
                    }

                    val seedArtist = current.favorites.firstOrNull()?.artist
                        ?: current.recent.firstOrNull()?.artist
                        ?: current.lastPlayed?.artist

                    val onlineQuery = if (mood == WaveMood.DEFAULT && !seedArtist.isNullOrBlank()) {
                        seedArtist
                    } else {
                        mood.query
                    }

                    val ytTracks = runCatching {
                        container.ytMusicSource.search(onlineQuery, limit = 10)
                    }.getOrDefault(emptyList())

                    val online = if (ytTracks.size >= 5) {
                        ytTracks
                    } else {
                        ytTracks + runCatching {
                            container.itunesSource.search(onlineQuery, limit = 14)
                        }.getOrDefault(emptyList())
                    }

                    val archive = if (online.size < 8) {
                        runCatching { container.archiveSource.search(mood.query, limit = 10) }
                            .getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }

                    buildList {
                        if (mood != WaveMood.DISCOVERY) {
                            addAll(current.favorites.shuffled().take(8))
                            addAll(current.recent.shuffled().take(6))
                            addAll(localPool.take(6))
                        }
                        addAll(online)
                        addAll(archive)
                    }.distinctBy { it.id }.shuffled()
                }
            }.getOrDefault(emptyList())

            _state.value = _state.value.copy(
                waveLoading = false,
                waveTracks = tracks,
                error = if (tracks.isEmpty()) "Не удалось собрать волну — проверьте сеть или добавьте треки" else null,
            )

            if (tracks.isNotEmpty()) {
                container.player.playAll(tracks, 0, shuffle = false)
            }
        }
    }

    fun play(tracks: List<Track>, index: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        container.player.playAll(tracks, index, shuffle)
    }
}
