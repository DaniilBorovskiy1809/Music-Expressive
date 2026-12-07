package com.expressive.music.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expressive.music.BuildConfig
import com.expressive.music.MusicApp
import com.expressive.music.data.db.DownloadEntity
import com.expressive.music.data.repo.ListeningStats
import com.expressive.music.data.update.AppUpdater
import com.expressive.music.data.update.UpdateInfo
import com.expressive.music.playback.EqPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class SettingsUiState(
    val offlineMode: Boolean = false,
    val showLocalDeviceMusic: Boolean = false,
    val eqPreset: EqPreset = EqPreset.FLAT,
    val bassBoostPercent: Int = 0,
    val dislikedCount: Int = 0,
    val stats: ListeningStats = ListeningStats(),
    val favoritesCount: Int = 0,
    val downloadsCount: Int = 0,
    val playlistsCount: Int = 0,
    val cacheSizeBytes: Long = 0L,
    val appVersion: String = BuildConfig.VERSION_NAME,
    val checkingUpdate: Boolean = false,
    val availableUpdate: UpdateInfo? = null,
    val updateProgress: Float? = null,
    val statusMessage: String? = null,
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as MusicApp).container

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                container.preferences.offlineMode,
                container.preferences.showLocalDeviceMusic,
                container.preferences.stats,
            ) { offline, showLocal, stats ->
                Triple(offline, showLocal, stats)
            }.collect { (offline, showLocal, stats) ->
                _state.value = _state.value.copy(
                    offlineMode = offline,
                    showLocalDeviceMusic = showLocal,
                    stats = stats,
                )
            }
        }
        viewModelScope.launch {
            container.library.favoriteIds().collect { ids ->
                _state.value = _state.value.copy(favoritesCount = ids.size)
            }
        }
        viewModelScope.launch {
            container.downloads.observe().collect { rows ->
                val done = rows.count { it.status == DownloadEntity.STATUS_DONE }
                _state.value = _state.value.copy(downloadsCount = done)
            }
        }
        viewModelScope.launch {
            container.library.playlists().collect { list ->
                _state.value = _state.value.copy(playlistsCount = list.size)
            }
        }
        viewModelScope.launch {
            container.preferences.eqPreset.collect { preset ->
                _state.value = _state.value.copy(eqPreset = preset)
            }
        }
        viewModelScope.launch {
            container.preferences.bassBoostPercent.collect { bass ->
                _state.value = _state.value.copy(bassBoostPercent = bass)
            }
        }
        viewModelScope.launch {
            container.preferences.dislikedIds.collect { ids ->
                _state.value = _state.value.copy(dislikedCount = ids.size)
            }
        }
        refreshCacheSize()
    }

    fun setOfflineMode(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setOfflineMode(enabled) }
    }

    fun setShowLocalDeviceMusic(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setShowLocalDeviceMusic(enabled) }
    }

    fun setEqPreset(preset: EqPreset) {
        viewModelScope.launch { container.preferences.setEqPreset(preset) }
    }

    fun setBassBoostPercent(percent: Int) {
        viewModelScope.launch { container.preferences.setBassBoostPercent(percent) }
    }

    fun clearDislikes() {
        viewModelScope.launch {
            container.preferences.clearDislikes()
            _state.value = _state.value.copy(statusMessage = "Список дизлайков очищен")
        }
    }

    fun resetStats() {
        viewModelScope.launch {
            container.preferences.resetStats()
            _state.value = _state.value.copy(statusMessage = "Статистика сброшена")
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                File(app.cacheDir, "updates").deleteRecursively()
                File(app.cacheDir, "image_cache").deleteRecursively()
                File(app.filesDir, "lyrics").deleteRecursively()
                File(app.filesDir, "covers").deleteRecursively()
            }
            refreshCacheSize()
            _state.value = _state.value.copy(statusMessage = "Кэш обложек и текстов очищен")
        }
    }

    fun dismissStatusMessage() {
        _state.value = _state.value.copy(statusMessage = null)
    }

    private fun refreshCacheSize() {
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                dirSize(File(app.cacheDir, "updates")) +
                    dirSize(File(app.cacheDir, "image_cache")) +
                    dirSize(File(app.filesDir, "lyrics")) +
                    dirSize(File(app.filesDir, "covers"))
            }
            _state.value = _state.value.copy(cacheSizeBytes = bytes)
        }
    }

    private fun dirSize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { dirSize(it) } ?: 0L
    }

    fun checkForUpdates() {
        if (_state.value.checkingUpdate) return
        viewModelScope.launch {
            _state.value = _state.value.copy(checkingUpdate = true, statusMessage = null)
            val update = AppUpdater.checkLatest(BuildConfig.VERSION_NAME)
            _state.value = _state.value.copy(
                checkingUpdate = false,
                availableUpdate = update,
                statusMessage = if (update == null) "У вас установлена последняя версия" else "Доступна версия ${update.version}",
            )
        }
    }

    fun installUpdate() {
        val update = _state.value.availableUpdate ?: return
        if (_state.value.updateProgress != null) return
        viewModelScope.launch {
            _state.value = _state.value.copy(updateProgress = 0.05f, statusMessage = null)
            val ok = AppUpdater.downloadAndInstall(
                context = getApplication(),
                apkUrl = update.downloadUrl,
                onProgress = { p -> _state.value = _state.value.copy(updateProgress = p) },
            )
            _state.value = _state.value.copy(
                updateProgress = null,
                statusMessage = if (ok) "Запущен установщик обновления" else "Не удалось скачать обновление",
            )
        }
    }
}
