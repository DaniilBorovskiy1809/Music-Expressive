package com.expressive.music.ui.settings

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expressive.music.BuildConfig
import com.expressive.music.MusicApp
import androidx.documentfile.provider.DocumentFile
import com.expressive.music.data.db.DownloadEntity
import com.expressive.music.data.repo.AccentPalette
import com.expressive.music.data.repo.ListeningStats
import com.expressive.music.data.repo.ThemeMode
import com.expressive.music.data.source.EclipseAddonAccess
import com.expressive.music.data.source.EclipseAuth
import com.expressive.music.data.source.EclipsePluginConfig
import com.expressive.music.data.source.StreamQuality
import com.expressive.music.data.source.YandexDeviceCode
import com.expressive.music.data.source.YandexMusicSource
import com.expressive.music.data.source.YandexPollResult
import com.expressive.music.data.update.AppUpdater
import com.expressive.music.data.update.UpdateInfo
import com.expressive.music.data.lyrics.LyricsSource
import com.expressive.music.playback.EqPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class SourceSetting(
    val id: String,
    val title: String,
    val enabled: Boolean,
)

data class LocalFolderInfo(
    val uri: String,
    val name: String,
)

data class SettingsUiState(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentPalette: AccentPalette = AccentPalette.MINT,
    val pureBlack: Boolean = false,
    val wavySeekBar: Boolean = true,
    val sourceSettings: List<SourceSetting> = emptyList(),
    val disabledSources: Set<String> = emptySet(),
    val defaultSearchSource: String? = null,
    val eclipsePlugins: List<EclipsePluginConfig> = emptyList(),
    val eclipsePluginBusy: Boolean = false,
    val eclipsePluginError: String? = null,
    /** Токен аккаунта Eclipse для аддонов с режимом Eclipse-Only. */
    val eclipseAccountToken: String? = null,
    val eclipseAccountEmail: String? = null,
    val eclipseAccountUserId: String? = null,
    val eclipseAuthBusy: Boolean = false,
    val eclipseAuthError: String? = null,
    val refreshing: Boolean = false,
    val downloadFolder: String = "Expressive",
    val sleepFade: Boolean = true,
    val sleepShake: Boolean = false,
    val autoBackup: Boolean = false,
    val lastBackupAt: Long? = null,
    val backupInProgress: Boolean = false,
    val offlineMode: Boolean = false,
    val showLocalDeviceMusic: Boolean = false,
    val eqPreset: EqPreset = EqPreset.FLAT,
    val eqEnabled: Boolean = false,
    val eqBands: List<Int> = List(5) { 0 },
    val lyricsSources: Set<String> = LyricsSource.allIds,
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
    val streamQuality: StreamQuality = StreamQuality.HIGH,
    val downloadQuality: StreamQuality = StreamQuality.HIGH,
    val askDownloadQuality: Boolean = true,
    val parallelDownloads: Boolean = false,
    val downloads: List<DownloadEntity> = emptyList(),
    val downloadsActiveCount: Int = 0,
    val yandexToken: String = "",
    val yandexLogin: String? = null,
    val yandexHasPlus: Boolean? = null,
    val yandexChecking: Boolean = false,
    val yandexError: String? = null,
    val yandexDeviceCode: YandexDeviceCode? = null,
    val yandexAuthPending: Boolean = false,
    val deezerArl: String = "",
    val localFolders: List<LocalFolderInfo> = emptyList(),
    val localFoldersOnly: Boolean = false,
    val batteryOptimizationIgnored: Boolean = false,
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
                val active = rows.count {
                    it.status == DownloadEntity.STATUS_QUEUED ||
                        it.status == DownloadEntity.STATUS_RUNNING
                }
                _state.value = _state.value.copy(
                    downloadsCount = done,
                    downloads = rows,
                    downloadsActiveCount = active,
                )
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
            container.preferences.eqEnabled.collect { enabled ->
                _state.value = _state.value.copy(eqEnabled = enabled)
            }
        }
        viewModelScope.launch {
            container.preferences.eqBands.collect { bands ->
                _state.value = _state.value.copy(eqBands = bands.toList())
            }
        }
        viewModelScope.launch {
            container.preferences.lyricsSources.collect { sources ->
                _state.value = _state.value.copy(lyricsSources = sources)
            }
        }
        viewModelScope.launch {
            container.preferences.dislikedIds.collect { ids ->
                _state.value = _state.value.copy(dislikedCount = ids.size)
            }
        }
        viewModelScope.launch {
            container.preferences.streamQuality.collect { quality ->
                _state.value = _state.value.copy(streamQuality = quality)
            }
        }
        viewModelScope.launch {
            container.preferences.downloadQuality.collect { quality ->
                _state.value = _state.value.copy(downloadQuality = quality)
            }
        }
        viewModelScope.launch {
            container.preferences.askDownloadQuality.collect { enabled ->
                _state.value = _state.value.copy(askDownloadQuality = enabled)
            }
        }
        viewModelScope.launch {
            container.preferences.parallelDownloads.collect { enabled ->
                _state.value = _state.value.copy(parallelDownloads = enabled)
            }
        }
        viewModelScope.launch {
            container.preferences.yandexToken.collect { token ->
                val normalized = token.orEmpty()
                _state.value = _state.value.copy(yandexToken = normalized)
                refreshYandexStatus(normalized)
            }
        }
        viewModelScope.launch {
            container.preferences.deezerArl.collect { arl ->
                _state.value = _state.value.copy(deezerArl = arl.orEmpty())
            }
        }
        viewModelScope.launch {
            container.preferences.localFolders.collect { uris ->
                val folders = uris.map { value ->
                    LocalFolderInfo(
                        uri = value,
                        name = runCatching {
                            DocumentFile.fromTreeUri(
                                getApplication<Application>(),
                                Uri.parse(value),
                            )?.name
                        }.getOrNull()?.takeIf { it.isNotBlank() }
                            ?: Uri.parse(value).lastPathSegment?.substringAfterLast(':')
                            ?: "Папка",
                    )
                }
                _state.value = _state.value.copy(localFolders = folders)
            }
        }
        viewModelScope.launch {
            container.preferences.localFoldersOnly.collect { enabled ->
                _state.value = _state.value.copy(localFoldersOnly = enabled)
            }
        }
        viewModelScope.launch {
            container.preferences.themeMode.collect { mode ->
                _state.value = _state.value.copy(themeMode = mode)
            }
        }
        viewModelScope.launch {
            container.preferences.accentPalette.collect { palette ->
                _state.value = _state.value.copy(accentPalette = palette)
            }
        }
        viewModelScope.launch {
            container.preferences.pureBlack.collect { enabled ->
                _state.value = _state.value.copy(pureBlack = enabled)
            }
        }
        viewModelScope.launch {
            container.preferences.wavySeekBar.collect { enabled ->
                _state.value = _state.value.copy(wavySeekBar = enabled)
            }
        }
        viewModelScope.launch {
            combine(
                container.preferences.disabledSources,
                container.eclipseManager.plugins,
            ) { disabled, plugins ->
                disabled to plugins
            }.collect { (disabled, plugins) ->
                val baseSettings = container.sources.map { source ->
                    SourceSetting(
                        id = source.id,
                        title = source.title,
                        enabled = source.id !in disabled,
                    )
                }
                _state.value = _state.value.copy(
                    sourceSettings = baseSettings,
                    disabledSources = disabled,
                    eclipsePlugins = plugins,
                )
            }
        }
        viewModelScope.launch {
            container.preferences.defaultSearchSource.collect { sourceId ->
                _state.value = _state.value.copy(defaultSearchSource = sourceId)
            }
        }
        viewModelScope.launch {
            container.preferences.eclipseAccountToken.collect { token ->
                _state.value = _state.value.copy(eclipseAccountToken = token)
            }
        }
        viewModelScope.launch {
            container.preferences.eclipseAccountEmail.collect { email ->
                _state.value = _state.value.copy(eclipseAccountEmail = email)
            }
        }
        viewModelScope.launch {
            container.preferences.eclipseAccountUserId.collect { userId ->
                _state.value = _state.value.copy(eclipseAccountUserId = userId)
            }
        }
        viewModelScope.launch {
            container.preferences.downloadFolder.collect { folder ->
                _state.value = _state.value.copy(downloadFolder = folder)
            }
        }
        viewModelScope.launch {
            container.preferences.sleepFade.collect { enabled ->
                _state.value = _state.value.copy(sleepFade = enabled)
            }
        }
        viewModelScope.launch {
            container.preferences.sleepShake.collect { enabled ->
                _state.value = _state.value.copy(sleepShake = enabled)
            }
        }
        viewModelScope.launch {
            container.preferences.autoBackup.collect { enabled ->
                _state.value = _state.value.copy(autoBackup = enabled)
            }
        }
        viewModelScope.launch {
            container.preferences.lastBackupAt.collect { at ->
                _state.value = _state.value.copy(lastBackupAt = at)
            }
        }
        refreshBatteryOptimization()
        refreshCacheSize()
    }

    fun refreshBatteryOptimization() {
        val app = getApplication<Application>()
        val powerManager = app.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignored = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && powerManager != null) {
            powerManager.isIgnoringBatteryOptimizations(app.packageName)
        } else {
            true
        }
        _state.value = _state.value.copy(batteryOptimizationIgnored = ignored)
    }

    /**
     * Открывает системный запрос на отключение оптимизации батареи для приложения,
     * чтобы Android и OEM-прошивки не убивали фоновый сервис воспроизведения.
     */
    fun requestIgnoreBatteryOptimization() {
        val app = getApplication<Application>()
        val packageUri = Uri.parse("package:${app.packageName}")
        val requests = listOf(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = packageUri
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
        val launched = requests.any { intent ->
            runCatching { app.startActivity(intent) }.isSuccess
        }
        if (!launched) {
            _state.value = _state.value.copy(
                statusMessage = "Не удалось открыть настройки батареи — отключите оптимизацию вручную",
            )
        }
    }

    fun setStreamQuality(quality: StreamQuality) {
        viewModelScope.launch { container.preferences.setStreamQuality(quality) }
    }

    fun setDownloadQuality(quality: StreamQuality) {
        viewModelScope.launch { container.preferences.setDownloadQuality(quality) }
    }

    fun setAskDownloadQuality(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setAskDownloadQuality(enabled) }
    }

    fun setParallelDownloads(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setParallelDownloads(enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { container.preferences.setThemeMode(mode) }
    }

    fun setAccentPalette(palette: AccentPalette) {
        viewModelScope.launch { container.preferences.setAccentPalette(palette) }
    }

    fun setPureBlack(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setPureBlack(enabled) }
    }

    fun setWavySeekBar(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setWavySeekBar(enabled) }
    }

    fun setSourceEnabled(sourceId: String, enabled: Boolean) {
        viewModelScope.launch { container.preferences.setSourceEnabled(sourceId, enabled) }
    }

    fun setDefaultSearchSource(sourceId: String?) {
        viewModelScope.launch { container.preferences.setDefaultSearchSource(sourceId) }
    }

    fun addEclipsePlugin(url: String, onSuccess: () -> Unit = {}) {
        if (_state.value.eclipsePluginBusy) return
        viewModelScope.launch {
            _state.value = _state.value.copy(eclipsePluginBusy = true, eclipsePluginError = null)
            val result = runCatching { container.eclipseManager.installOrUpdate(url) }
            result.fold(
                onSuccess = { plugin ->
                    _state.value = _state.value.copy(
                        eclipsePluginBusy = false,
                        eclipsePluginError = null,
                        statusMessage = "Плагин Eclipse «${plugin.name}» подключён",
                    )
                    onSuccess()
                },
                onFailure = { error ->
                    _state.value = _state.value.copy(
                        eclipsePluginBusy = false,
                        eclipsePluginError = error.message ?: "Не удалось загрузить плагин",
                    )
                },
            )
        }
    }

    fun refreshEclipsePlugin(pluginId: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(eclipsePluginBusy = true)
            val result = runCatching { container.eclipseManager.refreshManifest(pluginId) }
            _state.value = _state.value.copy(
                eclipsePluginBusy = false,
                statusMessage = result.fold(
                    onSuccess = { "Плагин «${it.name}» обновлён (v${it.version})" },
                    onFailure = { it.message ?: "Не удалось обновить плагин" },
                ),
            )
        }
    }

    fun removeEclipsePlugin(pluginId: String) {
        viewModelScope.launch {
            val sourceId = "${com.expressive.music.data.source.EclipsePluginSource.SOURCE_PREFIX}$pluginId"
            if (_state.value.defaultSearchSource == sourceId) {
                container.preferences.setDefaultSearchSource(null)
            }
            container.eclipseManager.remove(pluginId)
            _state.value = _state.value.copy(statusMessage = "Плагин Eclipse удалён")
        }
    }

    fun updateEclipsePluginSettings(pluginId: String, values: Map<String, String>) {
        viewModelScope.launch {
            container.eclipseManager.updateUserSettings(pluginId, values)
            _state.value = _state.value.copy(statusMessage = "Настройки плагина сохранены")
        }
    }

    fun clearEclipseError() {
        _state.value = _state.value.copy(eclipsePluginError = null)
    }

    /** Сохраняет токен аккаунта Eclipse вручную (резервный путь). */
    fun setEclipseAccountToken(token: String?) {
        viewModelScope.launch {
            container.preferences.setEclipseAccountToken(token)
            EclipseAddonAccess.clearAll()
            _state.value = _state.value.copy(
                eclipseAuthError = null,
                statusMessage = if (token.isNullOrBlank()) {
                    "Токен аккаунта Eclipse удалён"
                } else {
                    "Токен аккаунта Eclipse сохранён"
                },
            )
        }
    }

    /** Нативный вход по email и паролю через API Eclipse. */
    fun signInEclipse(email: String, password: String, onSuccess: () -> Unit = {}) {
        if (_state.value.eclipseAuthBusy) return
        viewModelScope.launch {
            _state.value = _state.value.copy(eclipseAuthBusy = true, eclipseAuthError = null)
            runCatching { EclipseAuth.login(email, password) }
                .onSuccess { session ->
                    container.preferences.setEclipseAccountToken(
                        token = session.token,
                        userId = session.user.id,
                        email = session.user.email,
                    )
                    EclipseAddonAccess.clearAll()
                    _state.value = _state.value.copy(
                        eclipseAuthBusy = false,
                        eclipseAuthError = null,
                        statusMessage = "Вы вошли в аккаунт Eclipse",
                    )
                    onSuccess()
                }
                .onFailure { error ->
                    _state.value = _state.value.copy(
                        eclipseAuthBusy = false,
                        eclipseAuthError = error.message ?: "Не удалось войти в Eclipse",
                    )
                }
        }
    }

    /** Регистрация нового аккаунта Eclipse. */
    fun registerEclipse(name: String, email: String, password: String, onSuccess: () -> Unit = {}) {
        if (_state.value.eclipseAuthBusy) return
        viewModelScope.launch {
            _state.value = _state.value.copy(eclipseAuthBusy = true, eclipseAuthError = null)
            runCatching { EclipseAuth.register(name, email, password) }
                .onSuccess { session ->
                    container.preferences.setEclipseAccountToken(
                        token = session.token,
                        userId = session.user.id,
                        email = session.user.email,
                    )
                    EclipseAddonAccess.clearAll()
                    _state.value = _state.value.copy(
                        eclipseAuthBusy = false,
                        eclipseAuthError = null,
                        statusMessage = "Аккаунт Eclipse создан",
                    )
                    onSuccess()
                }
                .onFailure { error ->
                    _state.value = _state.value.copy(
                        eclipseAuthBusy = false,
                        eclipseAuthError = error.message ?: "Не удалось создать аккаунт Eclipse",
                    )
                }
        }
    }

    fun signOutEclipse() {
        viewModelScope.launch {
            container.preferences.setEclipseAccountToken(null)
            EclipseAddonAccess.clearAll()
            _state.value = _state.value.copy(
                eclipseAuthError = null,
                statusMessage = "Вы вышли из аккаунта Eclipse",
            )
        }
    }

    fun clearEclipseAuthError() {
        _state.value = _state.value.copy(eclipseAuthError = null)
    }

    fun setDownloadFolder(folder: String) {
        viewModelScope.launch {
            container.preferences.setDownloadFolder(folder)
            _state.value = _state.value.copy(statusMessage = "Папка загрузок сохранена")
        }
    }

    fun setSleepFade(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setSleepFade(enabled) }
    }

    fun setSleepShake(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setSleepShake(enabled) }
    }

    fun setAutoBackup(enabled: Boolean) {
        viewModelScope.launch {
            container.preferences.setAutoBackup(enabled)
            if (enabled) {
                runCatching { container.backups.autoBackupIfDue(force = true) }
                _state.value = _state.value.copy(statusMessage = "Автоматическая копия создана")
            }
        }
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            _state.value = _state.value.copy(backupInProgress = true, statusMessage = null)
            val result = runCatching { container.backups.exportTo(uri) }
            _state.value = _state.value.copy(
                backupInProgress = false,
                statusMessage = result.fold(
                    onSuccess = { "Копия сохранена: ${it.tracks} треков, ${it.playlists} плейлистов" },
                    onFailure = { "Не удалось сохранить копию: ${it.message}" },
                ),
            )
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            _state.value = _state.value.copy(backupInProgress = true, statusMessage = null)
            val result = runCatching { container.backups.importFrom(uri) }
            _state.value = _state.value.copy(
                backupInProgress = false,
                statusMessage = result.fold(
                    onSuccess = { "Копия восстановлена: ${it.tracks} треков, ${it.playlists} плейлистов" },
                    onFailure = { "Не удалось восстановить копию: ${it.message}" },
                ),
            )
        }
    }

    fun retryDownload(trackId: String) {
        viewModelScope.launch {
            container.downloads.retry(trackId)
            _state.value = _state.value.copy(statusMessage = "Загрузка добавлена в очередь")
        }
    }

    fun retryAllFailed() {
        viewModelScope.launch { container.downloads.retryAllFailed() }
    }

    fun cancelDownload(trackId: String) {
        viewModelScope.launch { container.downloads.cancel(trackId) }
    }

    fun removeDownload(trackId: String) {
        viewModelScope.launch { container.downloads.remove(trackId) }
    }

    fun cancelAllDownloads() {
        viewModelScope.launch { container.downloads.cancelAll() }
    }

    // ---------------------------------------------------------------- Яндекс

    private var yandexCheckJob: Job? = null
    private var deviceAuthJob: Job? = null

    private fun refreshYandexStatus(token: String) {
        yandexCheckJob?.cancel()
        if (token.isBlank()) {
            _state.value = _state.value.copy(
                yandexLogin = null,
                yandexHasPlus = null,
                yandexChecking = false,
                yandexError = null,
            )
            return
        }
        yandexCheckJob = viewModelScope.launch {
            _state.value = _state.value.copy(yandexChecking = true, yandexError = null)
            val status = YandexMusicSource.accountStatus(token)
            _state.value = _state.value.copy(
                yandexChecking = false,
                yandexLogin = status.login,
                yandexHasPlus = status.hasPlus,
                yandexError = status.error,
            )
        }
    }

    fun setYandexToken(token: String) {
        viewModelScope.launch {
            container.preferences.setYandexToken(token)
            if (token.isBlank()) {
                _state.value = _state.value.copy(statusMessage = "Токен Яндекс Музыки удалён")
            } else {
                _state.value = _state.value.copy(statusMessage = "Токен Яндекс Музыки сохранён")
            }
        }
    }

    fun clearYandexToken() = setYandexToken("")

    fun setDeezerArl(arl: String) {
        viewModelScope.launch {
            container.preferences.setDeezerArl(arl)
            _state.value = _state.value.copy(
                statusMessage = if (arl.isBlank()) "Deezer отключён" else "Deezer подключён",
            )
        }
    }

    fun clearDeezerArl() = setDeezerArl("")

    fun addLocalFolder(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                getApplication<Application>().contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            val next = container.preferences.localFoldersOnce() + uri.toString()
            container.preferences.setLocalFolders(next)
            container.localSource.invalidateFolders()
            _state.value = _state.value.copy(statusMessage = "Папка добавлена в медиатеку")
        }
    }

    fun removeLocalFolder(uri: String) {
        viewModelScope.launch {
            runCatching {
                getApplication<Application>().contentResolver.releasePersistableUriPermission(
                    Uri.parse(uri),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            val next = container.preferences.localFoldersOnce() - uri
            container.preferences.setLocalFolders(next)
            container.localSource.invalidateFolders()
            _state.value = _state.value.copy(statusMessage = "Папка убрана из медиатеки")
        }
    }

    fun setLocalFoldersOnly(enabled: Boolean) {
        viewModelScope.launch {
            container.preferences.setLocalFoldersOnly(enabled)
            container.localSource.invalidateFolders()
        }
    }

    fun dismissYandexError() {
        _state.value = _state.value.copy(yandexError = null)
    }

    fun startYandexDeviceAuth() {
        if (deviceAuthJob?.isActive == true) return
        deviceAuthJob = viewModelScope.launch {
            _state.value = _state.value.copy(
                yandexAuthPending = true,
                yandexDeviceCode = null,
                yandexError = null,
            )
            val code = YandexMusicSource.requestDeviceCode()
            if (code == null) {
                _state.value = _state.value.copy(
                    yandexAuthPending = false,
                    yandexDeviceCode = null,
                    yandexError = "Не удалось получить код для входа в Яндекс",
                )
                return@launch
            }
            _state.value = _state.value.copy(yandexDeviceCode = code)
            val deadline = System.currentTimeMillis() + code.expiresIn.coerceAtLeast(30) * 1000L
            val intervalMs = code.interval.coerceAtLeast(3) * 1000L

            while (isActive && _state.value.yandexAuthPending && System.currentTimeMillis() < deadline) {
                delay(intervalMs)
                if (!isActive || !_state.value.yandexAuthPending) break
                when (val result = YandexMusicSource.pollDeviceToken(code.deviceCode)) {
                    is YandexPollResult.Token -> {
                        container.preferences.setYandexToken(result.accessToken)
                        _state.value = _state.value.copy(
                            yandexAuthPending = false,
                            yandexDeviceCode = null,
                            statusMessage = "Яндекс Музыка подключена",
                        )
                        return@launch
                    }
                    YandexPollResult.Pending -> Unit
                    is YandexPollResult.Error -> {
                        _state.value = _state.value.copy(
                            yandexAuthPending = false,
                            yandexDeviceCode = null,
                            yandexError = result.message,
                        )
                        return@launch
                    }
                }
            }

            if (_state.value.yandexAuthPending) {
                _state.value = _state.value.copy(
                    yandexAuthPending = false,
                    yandexDeviceCode = null,
                    yandexError = "Код входа истёк — попробуйте снова",
                )
            }
        }
    }

    fun cancelYandexDeviceAuth() {
        _state.value = _state.value.copy(
            yandexAuthPending = false,
            yandexDeviceCode = null,
        )
        deviceAuthJob?.cancel()
        deviceAuthJob = null
    }

    fun setOfflineMode(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setOfflineMode(enabled) }
    }

    fun setShowLocalDeviceMusic(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setShowLocalDeviceMusic(enabled) }
    }

    fun setEqPreset(preset: EqPreset) {
        viewModelScope.launch {
            container.preferences.setEqPreset(preset)
            if (!_state.value.eqEnabled) container.preferences.setEqEnabled(true)
        }
    }

    fun setEqEnabled(enabled: Boolean) {
        viewModelScope.launch { container.preferences.setEqEnabled(enabled) }
    }

    fun setEqBand(index: Int, levelMb: Int) {
        viewModelScope.launch {
            container.preferences.setEqBand(index, levelMb)
            if (!_state.value.eqEnabled) container.preferences.setEqEnabled(true)
        }
    }

    fun setLyricsSourceEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch { container.preferences.setLyricsSourceEnabled(id, enabled) }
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
                File(app.cacheDir, "local_art").deleteRecursively()
                File(app.filesDir, "lyrics").deleteRecursively()
                // filesDir/covers — это офлайн-обложки скачанных треков, а не
                // временный кэш. Их удаление оставляло «скачанное» без иконок.
            }
            refreshCacheSize()
            _state.value = _state.value.copy(statusMessage = "Кэш обновлений и изображений очищен")
        }
    }

    fun dismissStatusMessage() {
        _state.value = _state.value.copy(statusMessage = null)
    }

    /** Свайп-обновление настроек: размер кэша и статус аккаунта Яндекса. */
    fun refresh() {
        if (_state.value.refreshing) return
        viewModelScope.launch {
            _state.value = _state.value.copy(refreshing = true)
            val bytes = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                dirSize(File(app.cacheDir, "updates")) +
                    dirSize(File(app.cacheDir, "image_cache")) +
                    dirSize(File(app.cacheDir, "local_art")) +
                    dirSize(File(app.filesDir, "lyrics"))
            }
            val token = _state.value.yandexToken
            if (token.isNotBlank()) refreshYandexStatus(token)
            _state.value = _state.value.copy(refreshing = false, cacheSizeBytes = bytes)
        }
    }

    private fun refreshCacheSize() {
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                dirSize(File(app.cacheDir, "updates")) +
                    dirSize(File(app.cacheDir, "image_cache")) +
                    dirSize(File(app.cacheDir, "local_art")) +
                    dirSize(File(app.filesDir, "lyrics"))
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
