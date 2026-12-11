package com.expressive.music.data.repo

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import com.expressive.music.data.source.MonochromeTidalSource
import com.expressive.music.data.source.StreamQuality
import com.expressive.music.data.source.StreamQualityHolder
import com.expressive.music.data.source.DeezerSession
import com.expressive.music.data.source.EclipsePluginConfig
import com.expressive.music.data.source.YandexMusicSource
import com.expressive.music.data.source.YandexSession
import com.expressive.music.playback.AudioEffectsManager
import com.expressive.music.data.lyrics.LyricsSource
import com.expressive.music.playback.EqPreset
import com.expressive.music.playback.TrackCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "expressive_settings")

data class TrackStat(
    val title: String,
    val artist: String,
    val plays: Int,
)

data class ListeningStats(
    val totalPlays: Int = 0,
    val totalListenMs: Long = 0L,
    val uniqueArtists: Int = 0,
    val uniqueTracks: Int = 0,
    val topArtists: List<Pair<String, Int>> = emptyList(),
    val topTracks: List<TrackStat> = emptyList(),
)

enum class ThemeMode(val id: String, val label: String) {
    SYSTEM("system", "Системная"),
    LIGHT("light", "Светлая"),
    DARK("dark", "Тёмная");

    companion object {
        fun fromId(value: String?): ThemeMode =
            entries.firstOrNull { it.id == value } ?: DARK
    }
}

enum class AccentPalette(val id: String, val label: String) {
    MINT("mint", "Мята"),
    LAVENDER("lavender", "Лаванда"),
    BLUE("blue", "Небо"),
    ORANGE("orange", "Апельсин"),
    PINK("pink", "Роза"),
    SAND("sand", "Песок");

    companion object {
        fun fromId(value: String?): AccentPalette =
            entries.firstOrNull { it.id == value } ?: MINT
    }
}

/** Настройки приложения, офлайн-режим, видимость локальных файлов и статистика прослушиваний. */
class PreferencesRepository(private val context: Context) {

    private val keyLastTrack = stringPreferencesKey("last_track")
    private val keyOfflineMode = booleanPreferencesKey("offline_mode")
    private val keyShowLocalDeviceMusic = booleanPreferencesKey("show_local_device_music")
    private val keyTotalPlays = intPreferencesKey("stats_total_plays")
    private val keyTotalListenMs = longPreferencesKey("stats_total_listen_ms")
    private val keyArtistCounts = stringPreferencesKey("stats_artist_counts")
    private val keyTrackCounts = stringPreferencesKey("stats_track_counts")
    private val keyDislikedIds = stringSetPreferencesKey("disliked_track_ids")
    private val keyEqPreset = stringPreferencesKey("eq_preset")
    private val keyEqEnabled = booleanPreferencesKey("eq_enabled")
    private val keyEqBands = stringPreferencesKey("eq_band_levels")
    private val keyLyricsSources = stringSetPreferencesKey("lyrics_sources")
    private val keyStreamQuality = stringPreferencesKey("stream_quality")
    private val keyDownloadQuality = stringPreferencesKey("download_quality")
    private val keyAskDownloadQuality = booleanPreferencesKey("ask_download_quality")
    private val keyDownloadOption = stringPreferencesKey("download_option")
    private val keyParallelDownloads = booleanPreferencesKey("parallel_downloads")
    private val keyYandexToken = stringPreferencesKey("yandex_token")
    private val keyDeezerArl = stringPreferencesKey("deezer_arl")
    private val keyLocalFolders = stringSetPreferencesKey("local_folders")
    private val keyLocalFoldersOnly = booleanPreferencesKey("local_folders_only")
    private val keyThemeMode = stringPreferencesKey("theme_mode")
    private val keyAccentPalette = stringPreferencesKey("accent_palette")
    private val keyPureBlack = booleanPreferencesKey("pure_black")
    private val keyWavySeekBar = booleanPreferencesKey("wavy_seek_bar")
    private val keyDisabledSources = stringSetPreferencesKey("disabled_sources")
    private val keyDefaultSearchSource = stringPreferencesKey("default_search_source")
    private val keyEclipsePlugins = stringPreferencesKey("eclipse_plugins_json")
    private val keyEclipseAccountToken = stringPreferencesKey("eclipse_account_token")
    private val keyEclipseAccountUserId = stringPreferencesKey("eclipse_account_user_id")
    private val keyEclipseAccountEmail = stringPreferencesKey("eclipse_account_email")
    private val keyDownloadFolder = stringPreferencesKey("download_folder")
    private val keySleepFade = booleanPreferencesKey("sleep_fade")
    private val keySleepShake = booleanPreferencesKey("sleep_shake")
    private val keyAutoBackup = booleanPreferencesKey("auto_backup")
    private val keyLastBackupAt = longPreferencesKey("last_backup_at")

    private val countMapSerializer = MapSerializer(String.serializer(), Int.serializer())
    private val eclipseListSerializer = ListSerializer(EclipsePluginConfig.serializer())

    @Volatile
    var showLocalDeviceMusicCached: Boolean = false
        private set

    @Volatile
    var disabledSourcesCached: Set<String> = emptySet()
        private set

    @Volatile
    var sleepFadeCached: Boolean = true
        private set

    @Volatile
    var sleepShakeCached: Boolean = false
        private set

    @Volatile
    var localFoldersCached: Set<String> = emptySet()
        private set

    @Volatile
    var localFoldersOnlyCached: Boolean = false
        private set

    /** Токен аккаунта Eclipse — нужен для аддонов с режимом Eclipse-Only. */
    @Volatile
    var eclipseAccountTokenCached: String? = null
        private set

    @Volatile
    var eclipseAccountTokenLoaded: Boolean = false
        private set

    val lastPlayed: Flow<Track?> = context.settingsStore.data
        .map { prefs -> prefs[keyLastTrack]?.let { TrackCodec.decode(it) } }

    val offlineMode: Flow<Boolean> = context.settingsStore.data
        .map { prefs -> prefs[keyOfflineMode] ?: false }

    /** По умолчанию false — не показывать локальные аудиофайлы устройства. */
    val showLocalDeviceMusic: Flow<Boolean> = context.settingsStore.data
        .map { prefs ->
            val value = prefs[keyShowLocalDeviceMusic] ?: false
            showLocalDeviceMusicCached = value
            value
        }

    /** Качество стриминга: HIGH или LOSSLESS (с откатом на HIGH). */
    val streamQuality: Flow<StreamQuality> = context.settingsStore.data
        .map { prefs ->
            val value = StreamQuality.fromId(prefs[keyStreamQuality])
            StreamQualityHolder.cached = value
            value
        }

    /** Качество, которое используется именно для скачанных файлов. */
    val downloadQuality: Flow<StreamQuality> = context.settingsStore.data
        .map { prefs -> StreamQuality.fromId(prefs[keyDownloadQuality]) }

    /** Спрашивать качество в диалоге при каждом скачивании поддерживаемого источника. */
    val askDownloadQuality: Flow<Boolean> = context.settingsStore.data
        .map { prefs -> prefs[keyAskDownloadQuality] ?: true }

    /** Экспериментальный режим: несколько загрузок WorkManager параллельно. */
    val parallelDownloads: Flow<Boolean> = context.settingsStore.data
        .map { prefs -> prefs[keyParallelDownloads] ?: false }

    /** OAuth-токен Яндекс Музыки для доступа к аккаунту. */
    val yandexToken: Flow<String?> = context.settingsStore.data
        .map { prefs ->
            val value = prefs[keyYandexToken]?.trim()?.takeIf { it.isNotBlank() }
            YandexSession.token = value
            value
        }
        .distinctUntilChanged()

    /** ARL-cookie Deezer, полученный после входа в веб-версии. */
    val deezerArl: Flow<String?> = context.settingsStore.data
        .map { prefs ->
            val value = prefs[keyDeezerArl]?.trim()?.takeIf { it.isNotBlank() }
            DeezerSession.arl = value
            value
        }
        .distinctUntilChanged()

    /** SAF-деревья локальных папок, добавленных пользователем. */
    val localFolders: Flow<List<String>> = context.settingsStore.data
        .map { prefs ->
            val value = prefs[keyLocalFolders]?.toList()?.sorted().orEmpty()
            localFoldersCached = value.toSet()
            value
        }
        .distinctUntilChanged()

    /** SAF-режим: локальная музыка только из выбранных папок. */
    val localFoldersOnly: Flow<Boolean> = context.settingsStore.data
        .map { prefs ->
            val value = prefs[keyLocalFoldersOnly] ?: false
            localFoldersOnlyCached = value
            value
        }
        .distinctUntilChanged()

    val themeMode: Flow<ThemeMode> = context.settingsStore.data
        .map { prefs -> ThemeMode.fromId(prefs[keyThemeMode]) }

    val accentPalette: Flow<AccentPalette> = context.settingsStore.data
        .map { prefs -> AccentPalette.fromId(prefs[keyAccentPalette]) }

    val pureBlack: Flow<Boolean> = context.settingsStore.data
        .map { prefs -> prefs[keyPureBlack] ?: false }

    val wavySeekBar: Flow<Boolean> = context.settingsStore.data
        .map { prefs -> prefs[keyWavySeekBar] ?: true }

    /** Отключённые пользователем источники поиска. */
    val disabledSources: Flow<Set<String>> = context.settingsStore.data
        .map { prefs ->
            val value = prefs[keyDisabledSources] ?: emptySet()
            disabledSourcesCached = value
            value
        }

    /** Источник поиска по умолчанию (`null` — мультипоиск по всем включённым). */
    val defaultSearchSource: Flow<String?> = context.settingsStore.data
        .map { prefs ->
            prefs[keyDefaultSearchSource]?.trim()?.takeIf { it.isNotBlank() && it != "all" }
        }
        .distinctUntilChanged()

    /** Установленные плагины Eclipse. */
    val eclipsePlugins: Flow<List<EclipsePluginConfig>> = context.settingsStore.data
        .map { prefs ->
            val raw = prefs[keyEclipsePlugins]
            if (raw.isNullOrBlank()) emptyList()
            else runCatching { Http.json.decodeFromString(eclipseListSerializer, raw) }
                .getOrDefault(emptyList())
        }
        .distinctUntilChanged()

    /**
     * Токен аккаунта Eclipse (localStorage `eclipse_token` на eclipsemusic.app).
     * Через него клиент получает короткоживущий X-Eclipse-Access для защищённых аддонов.
     */
    val eclipseAccountToken: Flow<String?> = context.settingsStore.data
        .map { prefs ->
            val value = prefs[keyEclipseAccountToken]
                ?.trim()
                ?.removePrefix("Bearer ")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            eclipseAccountTokenCached = value
            eclipseAccountTokenLoaded = true
            value
        }
        .distinctUntilChanged()

    /** Email аккаунта Eclipse — показывается в настройках после нативного входа. */
    val eclipseAccountEmail: Flow<String?> = context.settingsStore.data
        .map { prefs -> prefs[keyEclipseAccountEmail]?.trim()?.takeIf { it.isNotBlank() } }
        .distinctUntilChanged()

    /** ID аккаунта Eclipse. */
    val eclipseAccountUserId: Flow<String?> = context.settingsStore.data
        .map { prefs -> prefs[keyEclipseAccountUserId]?.trim()?.takeIf { it.isNotBlank() } }
        .distinctUntilChanged()

    val downloadFolder: Flow<String> = context.settingsStore.data
        .map { prefs ->
            prefs[keyDownloadFolder]?.takeIf { it.isNotBlank() } ?: "Expressive"
        }

    val sleepFade: Flow<Boolean> = context.settingsStore.data
        .map { prefs ->
            val value = prefs[keySleepFade] ?: true
            sleepFadeCached = value
            value
        }

    val sleepShake: Flow<Boolean> = context.settingsStore.data
        .map { prefs ->
            val value = prefs[keySleepShake] ?: false
            sleepShakeCached = value
            value
        }

    val autoBackup: Flow<Boolean> = context.settingsStore.data
        .map { prefs -> prefs[keyAutoBackup] ?: false }

    val lastBackupAt: Flow<Long?> = context.settingsStore.data
        .map { prefs -> prefs[keyLastBackupAt] }

    val dislikedIds: Flow<Set<String>> = context.settingsStore.data
        .map { prefs -> prefs[keyDislikedIds] ?: emptySet() }

    val eqPreset: Flow<EqPreset> = context.settingsStore.data
        .map { prefs ->
            val preset = EqPreset.fromId(prefs[keyEqPreset])
            AudioEffectsManager.setPreset(preset)
            preset
        }

    /** По умолчанию эквалайзер выключен. */
    val eqEnabled: Flow<Boolean> = context.settingsStore.data
        .map { prefs ->
            val value = prefs[keyEqEnabled] ?: false
            AudioEffectsManager.setEnabled(value)
            value
        }

    val eqBands: Flow<IntArray> = context.settingsStore.data
        .map { prefs ->
            val value = decodeEqBands(prefs[keyEqBands])
            AudioEffectsManager.setBandLevels(value)
            value
        }

    val lyricsSources: Flow<Set<String>> = context.settingsStore.data
        .map { prefs -> prefs[keyLyricsSources] ?: LyricsSource.allIds }

    val stats: Flow<ListeningStats> = context.settingsStore.data
        .map { prefs ->
            val artistMap = decodeCounts(prefs[keyArtistCounts])
            val trackMap = decodeCounts(prefs[keyTrackCounts])

            val topArtists = artistMap.entries
                .sortedByDescending { it.value }
                .take(7)
                .map { it.key to it.value }

            val topTracks = trackMap.entries
                .sortedByDescending { it.value }
                .take(7)
                .map { (composite, plays) ->
                    val parts = composite.split("|||", limit = 2)
                    TrackStat(
                        title = parts.getOrElse(0) { composite },
                        artist = parts.getOrElse(1) { "" },
                        plays = plays,
                    )
                }

            ListeningStats(
                totalPlays = prefs[keyTotalPlays] ?: 0,
                totalListenMs = prefs[keyTotalListenMs] ?: 0L,
                uniqueArtists = artistMap.size,
                uniqueTracks = trackMap.size,
                topArtists = topArtists,
                topTracks = topTracks,
            )
        }

    private fun decodeCounts(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching { Http.json.decodeFromString(countMapSerializer, raw) }
            .getOrDefault(emptyMap())
    }

    suspend fun lastPlayedOnce(): Track? = lastPlayed.first()

    suspend fun isOfflineMode(): Boolean = offlineMode.first()

    suspend fun setOfflineMode(enabled: Boolean) {
        runCatching {
            context.settingsStore.edit { prefs -> prefs[keyOfflineMode] = enabled }
        }
    }

    suspend fun setShowLocalDeviceMusic(enabled: Boolean) {
        showLocalDeviceMusicCached = enabled
        runCatching {
            context.settingsStore.edit { prefs -> prefs[keyShowLocalDeviceMusic] = enabled }
        }
    }

    suspend fun showLocalDeviceMusicOnce(): Boolean = showLocalDeviceMusic.first()

    suspend fun setStreamQuality(quality: StreamQuality) {
        StreamQualityHolder.cached = quality
        // Старые ссылки выданы под прежнее качество — сбрасываем кэш.
        MonochromeTidalSource.invalidateStreams()
        YandexMusicSource.invalidateStreams()
        runCatching {
            context.settingsStore.edit { prefs -> prefs[keyStreamQuality] = quality.id }
        }
    }

    suspend fun setDownloadQuality(quality: StreamQuality) {
        runCatching {
            context.settingsStore.edit { prefs -> prefs[keyDownloadQuality] = quality.id }
        }
    }

    suspend fun setAskDownloadQuality(enabled: Boolean) {
        runCatching {
            context.settingsStore.edit { prefs -> prefs[keyAskDownloadQuality] = enabled }
        }
    }

    /** Последний конкретный вариант загрузки в формате `sourceId|optionId`. */
    suspend fun setDownloadOption(optionId: String, sourceId: String) {
        runCatching {
            context.settingsStore.edit { prefs ->
                prefs[keyDownloadOption] = "$sourceId|$optionId"
            }
        }
    }

    suspend fun setParallelDownloads(enabled: Boolean) {
        runCatching {
            context.settingsStore.edit { prefs -> prefs[keyParallelDownloads] = enabled }
        }
    }

    suspend fun setYandexToken(token: String?) {
        val normalized = token?.trim()?.takeIf { it.isNotBlank() }
        YandexSession.token = normalized
        YandexSession.uid = null
        if (normalized == null) {
            YandexSession.login = null
            YandexSession.hasPlus = null
        }
        YandexMusicSource.invalidateStreams()
        runCatching {
            context.settingsStore.edit { prefs ->
                if (normalized == null) prefs.remove(keyYandexToken)
                else prefs[keyYandexToken] = normalized
            }
        }
    }

    suspend fun setDeezerArl(arl: String?) {
        val raw = arl?.trim().orEmpty()
        val normalized = Regex("""(?:^|;\s*)arl=([^;]+)""")
            .find(raw)?.groupValues?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: raw.takeIf { it.isNotBlank() && !it.contains("arl=") }
        DeezerSession.arl = normalized
        DeezerSession.invalidate()
        runCatching {
            context.settingsStore.edit { prefs ->
                if (normalized == null) prefs.remove(keyDeezerArl)
                else prefs[keyDeezerArl] = normalized
            }
        }
    }

    suspend fun setLocalFolders(uris: Collection<String>) {
        val normalized = uris.map { it.trim() }.filter { it.isNotBlank() }.toSet()
        localFoldersCached = normalized
        runCatching {
            context.settingsStore.edit { prefs ->
                if (normalized.isEmpty()) prefs.remove(keyLocalFolders)
                else prefs[keyLocalFolders] = normalized
            }
        }
    }

    suspend fun setLocalFoldersOnly(enabled: Boolean) {
        localFoldersOnlyCached = enabled
        runCatching {
            context.settingsStore.edit { prefs -> prefs[keyLocalFoldersOnly] = enabled }
        }
    }

    suspend fun streamQualityOnce(): StreamQuality = streamQuality.first()

    suspend fun downloadQualityOnce(): StreamQuality = downloadQuality.first()

    suspend fun askDownloadQualityOnce(): Boolean = askDownloadQuality.first()

    suspend fun downloadOptionOnce(): String? =
        runCatching { context.settingsStore.data.first()[keyDownloadOption] }.getOrNull()

    suspend fun parallelDownloadsOnce(): Boolean = parallelDownloads.first()

    suspend fun yandexTokenOnce(): String? = yandexToken.first()

    suspend fun deezerArlOnce(): String? = deezerArl.first()

    suspend fun localFoldersOnce(): Set<String> = localFolders.first().toSet()

    suspend fun saveLastPlayed(track: Track) {
        runCatching {
            context.settingsStore.edit { prefs ->
                prefs[keyLastTrack] = Http.json.encodeToString(Track.serializer(), track)
            }
        }
    }

    suspend fun recordPlay(track: Track) {
        runCatching {
            context.settingsStore.edit { prefs ->
                prefs[keyTotalPlays] = (prefs[keyTotalPlays] ?: 0) + 1
                val addMs = (track.durationMs ?: 180_000L).coerceIn(30_000L, 12 * 60_000L)
                prefs[keyTotalListenMs] = (prefs[keyTotalListenMs] ?: 0L) + addMs

                val artist = track.displayArtist.trim()
                if (artist.isNotBlank() && artist != "Неизвестный исполнитель") {
                    val artistMap = decodeCounts(prefs[keyArtistCounts]).toMutableMap()
                    artistMap[artist] = (artistMap[artist] ?: 0) + 1
                    prefs[keyArtistCounts] = Http.json.encodeToString(countMapSerializer, artistMap)
                }

                val title = track.title.trim()
                if (title.isNotBlank()) {
                    val trackKey = "$title|||$artist"
                    val trackMap = decodeCounts(prefs[keyTrackCounts]).toMutableMap()
                    trackMap[trackKey] = (trackMap[trackKey] ?: 0) + 1
                    prefs[keyTrackCounts] = Http.json.encodeToString(countMapSerializer, trackMap)
                }
            }
        }
    }

    /** Заполняет статистику готовым срезом (используется демо-сборкой). */
    suspend fun seedListeningStats(
        totalPlays: Int,
        totalListenMs: Long,
        artistCounts: Map<String, Int>,
        trackCounts: Map<String, Int>,
    ) {
        runCatching {
            context.settingsStore.edit { prefs ->
                prefs[keyTotalPlays] = totalPlays
                prefs[keyTotalListenMs] = totalListenMs
                prefs[keyArtistCounts] = Http.json.encodeToString(countMapSerializer, artistCounts)
                prefs[keyTrackCounts] = Http.json.encodeToString(countMapSerializer, trackCounts)
            }
        }
    }

    suspend fun dislikedIdsOnce(): Set<String> = dislikedIds.first()

    suspend fun addDislike(trackId: String) {
        runCatching {
            context.settingsStore.edit { prefs ->
                val current = prefs[keyDislikedIds] ?: emptySet()
                prefs[keyDislikedIds] = current + trackId
            }
        }
    }

    suspend fun clearDislikes() {
        runCatching {
            context.settingsStore.edit { prefs -> prefs.remove(keyDislikedIds) }
        }
    }

    suspend fun setEqPreset(preset: EqPreset) {
        AudioEffectsManager.setPreset(preset)
        if (!preset.isCustom && preset.gainsMb.size == 5) AudioEffectsManager.setBandLevels(preset.gainsMb)
        runCatching {
            context.settingsStore.edit { prefs ->
                prefs[keyEqPreset] = preset.id
                if (!preset.isCustom && preset.gainsMb.size == 5) {
                    prefs[keyEqBands] = encodeEqBands(preset.gainsMb)
                }
            }
        }
    }

    suspend fun setEqEnabled(value: Boolean) {
        AudioEffectsManager.setEnabled(value)
        runCatching {
            context.settingsStore.edit { prefs -> prefs[keyEqEnabled] = value }
        }
    }

    suspend fun setEqBand(index: Int, levelMb: Int) {
        if (index !in 0..4) return
        var next = IntArray(5)
        runCatching {
            context.settingsStore.edit { prefs ->
                next = decodeEqBands(prefs[keyEqBands])
                next[index] = levelMb.coerceIn(-1200, 1200)
                prefs[keyEqBands] = encodeEqBands(next)
                prefs[keyEqPreset] = EqPreset.CUSTOM.id
            }
        }
        AudioEffectsManager.setBandLevels(next)
    }

    suspend fun setLyricsSourceEnabled(id: String, enabled: Boolean) {
        if (id !in LyricsSource.allIds) return
        runCatching {
            context.settingsStore.edit { prefs ->
                val current = (prefs[keyLyricsSources] ?: LyricsSource.allIds).toMutableSet()
                if (enabled) current.add(id) else current.remove(id)
                prefs[keyLyricsSources] = current
            }
        }
    }

    suspend fun lyricsSourcesOnce(): Set<String> =
        runCatching { lyricsSources.first() }.getOrDefault(LyricsSource.allIds)

    suspend fun setThemeMode(mode: ThemeMode) {
        runCatching {
            context.settingsStore.edit { prefs -> prefs[keyThemeMode] = mode.id }
        }
    }

    suspend fun setAccentPalette(palette: AccentPalette) {
        runCatching {
            context.settingsStore.edit { prefs -> prefs[keyAccentPalette] = palette.id }
        }
    }

    suspend fun setPureBlack(enabled: Boolean) {
        runCatching {
            context.settingsStore.edit { prefs -> prefs[keyPureBlack] = enabled }
        }
    }

    suspend fun setWavySeekBar(enabled: Boolean) {
        runCatching {
            context.settingsStore.edit { prefs -> prefs[keyWavySeekBar] = enabled }
        }
    }

    suspend fun setSourceEnabled(sourceId: String, enabled: Boolean) {
        runCatching {
            context.settingsStore.edit { prefs ->
                val current = (prefs[keyDisabledSources] ?: emptySet()).toMutableSet()
                if (enabled) current.remove(sourceId) else current.add(sourceId)
                prefs[keyDisabledSources] = current
                disabledSourcesCached = current
            }
        }
    }

    suspend fun setDefaultSearchSource(sourceId: String?) {
        val normalized = sourceId?.trim()?.takeIf { it.isNotBlank() && it != "all" }
        runCatching {
            context.settingsStore.edit { prefs ->
                if (normalized == null) prefs.remove(keyDefaultSearchSource)
                else prefs[keyDefaultSearchSource] = normalized
            }
        }
    }

    suspend fun defaultSearchSourceOnce(): String? = defaultSearchSource.first()

    suspend fun setEclipsePlugins(plugins: List<EclipsePluginConfig>) {
        val encoded = Http.json.encodeToString(eclipseListSerializer, plugins)
        runCatching {
            context.settingsStore.edit { prefs ->
                if (plugins.isEmpty()) prefs.remove(keyEclipsePlugins)
                else prefs[keyEclipsePlugins] = encoded
            }
        }
    }

    suspend fun eclipsePluginsOnce(): List<EclipsePluginConfig> = eclipsePlugins.first()

    suspend fun eclipseAccountTokenOnce(): String? =
        eclipseAccountToken.first().also {
            eclipseAccountTokenCached = it
            eclipseAccountTokenLoaded = true
        }

    /**
     * Сохраняет сессию Eclipse. При выходе (`token == null`) очищает также
     * email и id аккаунта.
     */
    suspend fun setEclipseAccountToken(
        token: String?,
        userId: String? = null,
        email: String? = null,
    ) {
        val normalized = token
            ?.trim()
            ?.removePrefix("Bearer ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        val cleanUserId = userId?.trim()?.takeIf { it.isNotBlank() }
        val cleanEmail = email?.trim()?.takeIf { it.isNotBlank() }
        eclipseAccountTokenCached = normalized
        eclipseAccountTokenLoaded = true
        runCatching {
            context.settingsStore.edit { prefs ->
                if (normalized == null) {
                    prefs.remove(keyEclipseAccountToken)
                    prefs.remove(keyEclipseAccountUserId)
                    prefs.remove(keyEclipseAccountEmail)
                } else {
                    prefs[keyEclipseAccountToken] = normalized
                    if (cleanUserId == null) prefs.remove(keyEclipseAccountUserId)
                    else prefs[keyEclipseAccountUserId] = cleanUserId
                    if (cleanEmail == null) prefs.remove(keyEclipseAccountEmail)
                    else prefs[keyEclipseAccountEmail] = cleanEmail
                }
            }
        }
    }

    suspend fun setDownloadFolder(folder: String) {
        val normalized = folder.trim()
            .replace(Regex("""[\\/:*?"<>|]+"""), " ")
            .trim()
            .ifBlank { "Expressive" }
        runCatching {
            context.settingsStore.edit { prefs -> prefs[keyDownloadFolder] = normalized }
        }
    }

    suspend fun setSleepFade(enabled: Boolean) {
        sleepFadeCached = enabled
        runCatching {
            context.settingsStore.edit { prefs -> prefs[keySleepFade] = enabled }
        }
    }

    suspend fun setSleepShake(enabled: Boolean) {
        sleepShakeCached = enabled
        runCatching {
            context.settingsStore.edit { prefs -> prefs[keySleepShake] = enabled }
        }
    }

    suspend fun setAutoBackup(enabled: Boolean) {
        runCatching {
            context.settingsStore.edit { prefs -> prefs[keyAutoBackup] = enabled }
        }
    }

    suspend fun setLastBackupAt(timestampMs: Long) {
        runCatching {
            context.settingsStore.edit { prefs -> prefs[keyLastBackupAt] = timestampMs }
        }
    }

    suspend fun downloadFolderOnce(): String = downloadFolder.first()

    suspend fun sleepFadeOnce(): Boolean = sleepFade.first()

    suspend fun sleepShakeOnce(): Boolean = sleepShake.first()

    suspend fun resetStats() {
        runCatching {
            context.settingsStore.edit { prefs ->
                prefs[keyTotalPlays] = 0
                prefs[keyTotalListenMs] = 0L
                prefs.remove(keyArtistCounts)
                prefs.remove(keyTrackCounts)
            }
        }
    }

    /** Снимок DataStore для резервной копии: значение кодируется с типом. */
    suspend fun exportSettingsSnapshot(): Map<String, String> = context.settingsStore.data
        .first()
        .asMap()
        .mapNotNull { (key, value) ->
            val encoded = when (value) {
                is Boolean -> "b:$value"
                is Int -> "i:$value"
                is Long -> "l:$value"
                is Float -> "f:$value"
                is String -> "s:$value"
                is Set<*> -> "ss:" + value.filterIsInstance<String>().joinToString("\u001F")
                else -> null
            }
            encoded?.let { key.name to it }
        }
        .toMap()

    suspend fun importSettingsSnapshot(values: Map<String, String>) {
        if (values.isEmpty()) return
        runCatching {
            context.settingsStore.edit { prefs ->
                values.forEach { (name, encoded) ->
                    when {
                        encoded.startsWith("b:") ->
                            prefs[booleanPreferencesKey(name)] = encoded.removePrefix("b:").toBooleanStrictOrNull() ?: return@forEach
                        encoded.startsWith("i:") ->
                            prefs[intPreferencesKey(name)] = encoded.removePrefix("i:").toIntOrNull() ?: return@forEach
                        encoded.startsWith("l:") ->
                            prefs[longPreferencesKey(name)] = encoded.removePrefix("l:").toLongOrNull() ?: return@forEach
                        encoded.startsWith("f:") ->
                            prefs[floatPreferencesKey(name)] = encoded.removePrefix("f:").toFloatOrNull() ?: return@forEach
                        encoded.startsWith("ss:") -> {
                            val raw = encoded.removePrefix("ss:")
                            prefs[stringSetPreferencesKey(name)] =
                                if (raw.isBlank()) emptySet() else raw.split("\u001F").toSet()
                        }
                        encoded.startsWith("s:") ->
                            prefs[stringPreferencesKey(name)] = encoded.removePrefix("s:")
                    }
                }
            }
        }
    }

    suspend fun lastBackupAtOnce(): Long? = lastBackupAt.first()
    private fun decodeEqBands(raw: String?): IntArray {
        val values = raw?.split(',')?.mapNotNull { it.trim().toIntOrNull() }.orEmpty()
        return IntArray(5) { index ->
            (values.getOrNull(index) ?: 0).coerceIn(-1200, 1200)
        }
    }

    private fun encodeEqBands(values: IntArray): String =
        IntArray(5) { index -> (values.getOrNull(index) ?: 0).coerceIn(-1200, 1200) }
            .joinToString(",")

}
