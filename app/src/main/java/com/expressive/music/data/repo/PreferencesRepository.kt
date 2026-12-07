package com.expressive.music.data.repo

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import com.expressive.music.playback.TrackCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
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

/** Настройки приложения, офлайн-режим, видимость локальных файлов и статистика прослушиваний. */
class PreferencesRepository(private val context: Context) {

    private val keyLastTrack = stringPreferencesKey("last_track")
    private val keyOfflineMode = booleanPreferencesKey("offline_mode")
    private val keyShowLocalDeviceMusic = booleanPreferencesKey("show_local_device_music")
    private val keyTotalPlays = intPreferencesKey("stats_total_plays")
    private val keyTotalListenMs = longPreferencesKey("stats_total_listen_ms")
    private val keyArtistCounts = stringPreferencesKey("stats_artist_counts")
    private val keyTrackCounts = stringPreferencesKey("stats_track_counts")

    private val countMapSerializer = MapSerializer(String.serializer(), Int.serializer())

    @Volatile
    var showLocalDeviceMusicCached: Boolean = false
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
}
