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

data class ListeningStats(
    val totalPlays: Int = 0,
    val totalListenMs: Long = 0L,
    val topArtists: List<Pair<String, Int>> = emptyList(),
)

/** Настройки приложения, офлайн-режим, видимость локальных файлов и статистика прослушиваний. */
class PreferencesRepository(private val context: Context) {

    private val keyLastTrack = stringPreferencesKey("last_track")
    private val keyOfflineMode = booleanPreferencesKey("offline_mode")
    private val keyShowLocalDeviceMusic = booleanPreferencesKey("show_local_device_music")
    private val keyTotalPlays = intPreferencesKey("stats_total_plays")
    private val keyTotalListenMs = longPreferencesKey("stats_total_listen_ms")
    private val keyArtistCounts = stringPreferencesKey("stats_artist_counts")

    private val artistMapSerializer = MapSerializer(String.serializer(), Int.serializer())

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
            val rawArtists = prefs[keyArtistCounts]
            val map = if (rawArtists.isNullOrBlank()) {
                emptyMap()
            } else {
                runCatching { Http.json.decodeFromString(artistMapSerializer, rawArtists) }
                    .getOrDefault(emptyMap())
            }
            ListeningStats(
                totalPlays = prefs[keyTotalPlays] ?: 0,
                totalListenMs = prefs[keyTotalListenMs] ?: 0L,
                topArtists = map.entries
                    .sortedByDescending { it.value }
                    .take(5)
                    .map { it.key to it.value },
            )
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
                    val currentMap = prefs[keyArtistCounts]
                        ?.let { runCatching { Http.json.decodeFromString(artistMapSerializer, it) }.getOrNull() }
                        ?.toMutableMap()
                        ?: mutableMapOf()
                    currentMap[artist] = (currentMap[artist] ?: 0) + 1
                    prefs[keyArtistCounts] = Http.json.encodeToString(artistMapSerializer, currentMap)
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
            }
        }
    }
}
