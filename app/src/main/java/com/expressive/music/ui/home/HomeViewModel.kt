package com.expressive.music.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expressive.music.BuildConfig
import com.expressive.music.MusicApp
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.MusicContentFilter
import com.expressive.music.data.model.Track
import com.expressive.music.data.model.TrackKeys
import com.expressive.music.data.update.AppUpdater
import com.expressive.music.data.update.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
        query = "indie electronic pop hits",
        accentHex = 0xFF4BF2A1,
        secondaryHex = 0xFF7B61FF,
    ),
    ENERGETIC(
        label = "Бодрое",
        subtitle = "Энергия и драйв",
        query = "upbeat dance rock workout",
        accentHex = 0xFFFF5E7E,
        secondaryHex = 0xFFFF9E3D,
    ),
    CHILL(
        label = "Спокойное",
        subtitle = "Мягкий ритм и уют",
        query = "lofi chillout ambient soul",
        accentHex = 0xFF38E8B0,
        secondaryHex = 0xFF2CB5E8,
    ),
    FOCUS(
        label = "Для работы",
        subtitle = "Без лишних слов",
        query = "instrumental synthwave deep focus",
        accentHex = 0xFF8C73FF,
        secondaryHex = 0xFF38BDF8,
    ),
    NIGHT(
        label = "Ночь",
        subtitle = "Ночной город и неон",
        query = "night drive dream pop retrowave",
        accentHex = 0xFF4CC9F0,
        secondaryHex = 0xFF5A67F2,
    ),
    DISCOVERY(
        label = "Незнакомое",
        subtitle = "Новые имена и открытия",
        query = "alternative indie electronic discovery",
        accentHex = 0xFFFF7A45,
        secondaryHex = 0xFFB066FF,
    ),
}

enum class WaveCharacter(val label: String) {
    FAMILIAR("Знакомое"),
    BALANCED("Баланс"),
    NEW("Новое"),
}

data class HomeState(
    val loading: Boolean = true,
    val offlineMode: Boolean = false,
    val waveMood: WaveMood = WaveMood.DEFAULT,
    val waveCharacter: WaveCharacter = WaveCharacter.BALANCED,
    val waveLoading: Boolean = false,
    val waveActive: Boolean = false,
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
                    val allLibrary = container.library.allTracks()
                    val recent = container.library.recent(16).ifEmpty { allLibrary.take(16) }
                    val favorites = container.library.favorites().first().take(16)
                    val albums = container.library.albums().take(16)
                    val enrichedRecent = container.library.enrich(recent)

                    val dailyMix = interleaveByArtist(
                        MusicContentFilter.filterMusic(
                            buildList {
                                addAll(favorites)
                                addAll(enrichedRecent)
                                addAll(allLibrary.take(30))
                            }.distinctBy { it.lyricsKey }.shuffled(),
                        ),
                    ).take(24)

                    _state.value.copy(
                        loading = false,
                        dailyMix = dailyMix,
                        lastPlayed = lastPlayed,
                        recent = enrichedRecent,
                        favorites = favorites,
                        albums = albums,
                        hasLocalMusic = allLibrary.isNotEmpty(),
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
        _state.value = _state.value.copy(waveMood = mood, waveActive = false)
    }

    fun selectCharacter(character: WaveCharacter) {
        if (_state.value.waveCharacter == character) return
        _state.value = _state.value.copy(waveCharacter = character, waveActive = false)
    }

    /**
     * Персональная «Моя волна»:
     * - Учитывает топ-артистов из статистики, избранное, медиатеку, настроение и характер (Знакомое / Баланс / Новое).
     * - Ищет полноценные треки параллельно в Tidal + YouTube Music (без 30-секундных превью).
     * - Убирает дубли и чередует исполнителей, чтобы один артист не шёл дважды подряд.
     */
    fun startMyWave(
        mood: WaveMood = _state.value.waveMood,
        character: WaveCharacter = _state.value.waveCharacter,
    ) {
        viewModelScope.launch {
            _state.value = _state.value.copy(
                waveMood = mood,
                waveCharacter = character,
                waveLoading = true,
                error = null,
            )

            val tracks = runCatching {
                withContext(Dispatchers.IO) {
                    val current = _state.value
                    val disliked = container.preferences.dislikedIdsOnce()
                    val allLibrary = MusicContentFilter.filterMusic(
                        container.library.allTracks().filterNot { it.id in disliked },
                    )
                    val offlinePool = allLibrary.filter { it.isLocal }.distinctBy { it.lyricsKey }.shuffled()

                    if (current.offlineMode) {
                        return@withContext interleaveByArtist(offlinePool)
                    }

                    val stats = container.preferences.stats.first()
                    val tasteArtists = buildList {
                        addAll(stats.topArtists.map { it.first })
                        addAll(current.favorites.map { it.artist })
                        addAll(allLibrary.map { it.artist })
                        current.lastPlayed?.artist?.let { add(it) }
                    }
                        .map { it.trim() }
                        .filter { it.isNotBlank() && it != "Неизвестный исполнитель" && it != "<unknown>" }
                        .distinctBy { TrackKeys.normalize(it) }
                        .shuffled()

                    val seedQueries = buildList {
                        if (mood == WaveMood.DEFAULT && tasteArtists.isNotEmpty()) {
                            tasteArtists.take(2).forEach { add(it) }
                            add("${tasteArtists.first()} mix")
                        } else if (mood != WaveMood.DISCOVERY && character != WaveCharacter.NEW && tasteArtists.isNotEmpty()) {
                            add(mood.query)
                            add("${tasteArtists.first()} ${mood.query.substringBefore(' ')}")
                        } else {
                            add(mood.query)
                        }
                    }.distinct().take(3)

                    val monochromeSource = container.sources.firstOrNull { it.id == "monochrome" }
                    val onlinePool = coroutineScope {
                        val jobs = seedQueries.flatMap { q ->
                            listOf(
                                async {
                                    runCatching { container.ytMusicSource.search(q, limit = 10) }
                                        .getOrDefault(emptyList())
                                },
                                async {
                                    runCatching { monochromeSource?.search(q, limit = 10).orEmpty() }
                                        .getOrDefault(emptyList())
                                },
                            )
                        }
                        jobs.flatMap { it.await() }
                    }.filterNot { it.id in disliked }
                        .distinctBy { it.lyricsKey }
                        .filter(MusicContentFilter::isMusic)
                        .shuffled()

                    val familiarPool = buildList {
                        addAll(current.favorites.shuffled())
                        addAll(allLibrary.shuffled())
                    }.distinctBy { it.lyricsKey }
                    val knownKeys = familiarPool.map { it.lyricsKey }.toSet()

                    val freshOnline = onlinePool.filterNot { it.lyricsKey in knownKeys }

                    val combined = when {
                        mood == WaveMood.DISCOVERY || character == WaveCharacter.NEW -> {
                            (freshOnline.ifEmpty { onlinePool }).take(30)
                        }
                        character == WaveCharacter.FAMILIAR -> {
                            (familiarPool.take(18) + freshOnline.take(8)).distinctBy { it.lyricsKey }
                        }
                        else -> {
                            (familiarPool.take(10) + freshOnline.take(18)).distinctBy { it.lyricsKey }
                        }
                    }

                    val fallback = if (combined.size < 6) {
                        val arch = runCatching { container.archiveSource.search(mood.query, limit = 10) }
                            .getOrDefault(emptyList())
                        (combined + onlinePool + arch + familiarPool).distinctBy { it.lyricsKey }
                    } else {
                        combined
                    }

                    interleaveByArtist(
                        MusicContentFilter.filterMusic(fallback.shuffled()),
                    ).take(32)
                }
            }.getOrDefault(emptyList())

            _state.value = _state.value.copy(
                waveLoading = false,
                waveActive = tracks.isNotEmpty(),
                waveTracks = tracks,
                error = if (tracks.isEmpty()) "Не удалось собрать волну — проверьте сеть или добавьте треки" else null,
            )

            if (tracks.isNotEmpty()) {
                container.player.playAll(tracks, 0, shuffle = false)
            }
        }
    }

    /** «Чарт дня» (Яндекс Музыка / Spotify Top 50). */
    fun startTopChart() {
        viewModelScope.launch {
            _state.value = _state.value.copy(waveLoading = true, error = null)
            val tracks = runCatching {
                withContext(Dispatchers.IO) {
                    val disliked = container.preferences.dislikedIdsOnce()
                    val monochrome = container.sources.firstOrNull { it.id == "monochrome" }
                    val found = coroutineScope {
                        val a = async { runCatching { container.ytMusicSource.search("top hits 2026 chart", limit = 15) }.getOrDefault(emptyList()) }
                        val b = async { runCatching { monochrome?.search("top hits chart", limit = 15).orEmpty() }.getOrDefault(emptyList()) }
                        a.await() + b.await()
                    }
                    interleaveByArtist(
                        MusicContentFilter.filterMusic(
                            found.filterNot { it.id in disliked }.distinctBy { it.lyricsKey }.shuffled(),
                        ),
                    ).take(30)
                }
            }.getOrDefault(emptyList())

            _state.value = _state.value.copy(
                waveLoading = false,
                error = if (tracks.isEmpty()) "Не удалось загрузить чарт" else null,
            )
            if (tracks.isNotEmpty()) {
                container.player.playAll(tracks, 0, shuffle = false)
            }
        }
    }

    fun play(tracks: List<Track>, index: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        _state.value = _state.value.copy(waveActive = false)
        container.player.playAll(tracks, index, shuffle)
    }

    companion object {
        /**
         * Чередует треки разных исполнителей, чтобы один артист не звучал дважды подряд,
         * сохраняя разнообразие и естественный поток «Моей волны».
         */
        fun interleaveByArtist(tracks: List<Track>): List<Track> {
            if (tracks.size <= 2) return tracks
            val remaining = tracks.toMutableList()
            val result = ArrayList<Track>(tracks.size)
            var lastArtistKey: String? = null

            while (remaining.isNotEmpty()) {
                val nextIdx = remaining.indexOfFirst { track ->
                    val key = TrackKeys.normalize(track.artist)
                    key.isBlank() || key != lastArtistKey
                }.takeIf { it >= 0 } ?: 0

                val chosen = remaining.removeAt(nextIdx)
                result.add(chosen)
                lastArtistKey = TrackKeys.normalize(chosen.artist).takeIf { it.isNotBlank() }
            }
            return result
        }
    }
}
