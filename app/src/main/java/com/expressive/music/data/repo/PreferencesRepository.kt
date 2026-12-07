package com.expressive.music.data.repo

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import com.expressive.music.playback.TrackCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "expressive_settings")

/** Небольшие настройки: последний трек, последний экран. */
class PreferencesRepository(private val context: Context) {

    private val keyLastTrack = stringPreferencesKey("last_track")
    private val keyOfflineMode = booleanPreferencesKey("offline_mode")

    val lastPlayed: Flow<Track?> = context.settingsStore.data
        .map { prefs -> prefs[keyLastTrack]?.let { TrackCodec.decode(it) } }

    val offlineMode: Flow<Boolean> = context.settingsStore.data
        .map { prefs -> prefs[keyOfflineMode] ?: false }

    suspend fun isOfflineMode(): Boolean = offlineMode.first()

    suspend fun setOfflineMode(enabled: Boolean) {
        runCatching {
            context.settingsStore.edit { prefs ->
                prefs[keyOfflineMode] = enabled
            }
        }
    }

    suspend fun lastPlayedOnce(): Track? = lastPlayed.first()

    suspend fun saveLastPlayed(track: Track) {
        runCatching {
            context.settingsStore.edit { prefs ->
                prefs[keyLastTrack] = Http.json.encodeToString(Track.serializer(), track)
            }
        }
    }
}
