package com.expressive.music.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.ThumbDownOffAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Waves
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expressive.music.data.db.DownloadEntity
import com.expressive.music.data.lyrics.LyricsSource
import com.expressive.music.data.repo.AccentPalette
import com.expressive.music.data.repo.ThemeMode
import com.expressive.music.data.repo.TrackStat
import com.expressive.music.data.source.EclipseAuth
import com.expressive.music.data.source.EclipseOAuthProvider
import com.expressive.music.data.source.EclipsePluginConfig
import com.expressive.music.data.source.StreamQuality
import com.expressive.music.playback.EqPreset
import com.expressive.music.ui.components.Chip
import com.expressive.music.ui.components.ConfirmDialog
import com.expressive.music.ui.components.ConnectedButtonGroup
import com.expressive.music.ui.components.ConnectedGroupItem
import com.expressive.music.ui.components.DividerThin
import com.expressive.music.ui.components.EmptyState
import com.expressive.music.ui.components.ExpressivePullToRefresh
import com.expressive.music.ui.components.WavyProgressIndicator
import com.expressive.music.ui.theme.ExpressiveCorners
import com.expressive.music.ui.theme.HeroCookieShape

private enum class SettingsTab { SETTINGS, STATS }

private enum class EclipseAuthMode { LOGIN, REGISTER }

@Composable
fun SettingsScreen(
    onArtistClick: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshBatteryOptimization()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var activeTab by remember { mutableStateOf(SettingsTab.SETTINGS) }
    var confirmResetStats by remember { mutableStateOf(false) }
    var showYandexTokenDialog by remember { mutableStateOf(false) }
    var yandexTokenInput by remember { mutableStateOf("") }
    var showYandexDeviceDialog by remember { mutableStateOf(false) }
    var showDeezerLogin by remember { mutableStateOf(false) }
    var showDeezerTokenDialog by remember { mutableStateOf(false) }
    var deezerTokenInput by remember { mutableStateOf("") }
    var showDefaultSearchDialog by remember { mutableStateOf(false) }
    var showAddEclipseDialog by remember { mutableStateOf(false) }
    var eclipseUrlInput by remember { mutableStateOf("") }
    var editingEclipsePlugin by remember { mutableStateOf<EclipsePluginConfig?>(null) }
    var pendingDeleteEclipse by remember { mutableStateOf<EclipsePluginConfig?>(null) }
    var showEclipseTokenDialog by remember { mutableStateOf(false) }
    var eclipseTokenInput by remember { mutableStateOf("") }
    var showEclipseAuthDialog by remember { mutableStateOf(false) }
    var eclipseAuthMode by remember { mutableStateOf(EclipseAuthMode.LOGIN) }
    var eclipseAuthEmail by remember { mutableStateOf("") }
    var eclipseAuthPassword by remember { mutableStateOf("") }
    var eclipseAuthName by remember { mutableStateOf("") }
    var showDownloadQueue by remember { mutableStateOf(false) }
    var showDownloadFolderDialog by remember { mutableStateOf(false) }
    var downloadFolderInput by remember(state.downloadFolder) { mutableStateOf(state.downloadFolder) }
    var settingsQuery by remember { mutableStateOf("") }
    var showSettingsHints by remember { mutableStateOf(false) }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri -> if (uri != null) viewModel.exportBackup(uri) }
    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) viewModel.importBackup(uri) }
    val folderPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri -> if (uri != null) viewModel.addLocalFolder(uri) }

    androidx.compose.runtime.LaunchedEffect(state.yandexToken) {
        if (state.yandexToken.isNotBlank()) {
            showYandexDeviceDialog = false
            showYandexTokenDialog = false
        }
    }
    androidx.compose.runtime.LaunchedEffect(state.deezerArl) {
        if (state.deezerArl.isNotBlank()) {
            showDeezerLogin = false
            showDeezerTokenDialog = false
        }
    }

    val tabItems = remember {
        listOf(
            ConnectedGroupItem(SettingsTab.SETTINGS.name, "Настройки", Icons.Default.Tune),
            ConnectedGroupItem(SettingsTab.STATS.name, "Статистика", Icons.Default.BarChart),
        )
    }
    val normalizedQuery = settingsQuery.trim().lowercase()
    fun matchesSection(vararg keywords: String): Boolean =
        normalizedQuery.isBlank() || keywords.any { it.lowercase().contains(normalizedQuery) }

    ExpressivePullToRefresh(
        isRefreshing = state.refreshing,
        onRefresh = viewModel::refresh,
        modifier = modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
        // Editorial header + isolated cookie profile emblem
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (activeTab == SettingsTab.SETTINGS) "Параметры" else "Ваши итоги",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = if (activeTab == SettingsTab.SETTINGS) "Настройки" else "Статистика",
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(HeroCookieShape)
                        .background(MaterialTheme.colorScheme.tertiaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }

        // Clean 2-tab ConnectedButtonGroup: Settings vs Statistics
        item {
            ConnectedButtonGroup(
                items = tabItems,
                selectedId = activeTab.name,
                onSelect = { id ->
                    activeTab = if (id == SettingsTab.STATS.name) SettingsTab.STATS else SettingsTab.SETTINGS
                },
                showCheckmark = false,
            )
        }

        if (activeTab == SettingsTab.SETTINGS) {
            item {
                OutlinedTextField(
                    value = settingsQuery,
                    onValueChange = { settingsQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(ExpressiveCorners.Large),
                    placeholder = { Text("Найти настройку: тема, звук, загрузки…") },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (settingsQuery.isNotBlank()) {
                            IconButton(onClick = { settingsQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Очистить")
                            }
                        }
                    },
                )
            }
        }

        // Status banner if present
        state.statusMessage?.let { msg ->
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(ExpressiveCorners.Large))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = viewModel::dismissStatusMessage) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Закрыть",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        if (activeTab == SettingsTab.SETTINGS) {
            if (matchesSection("внешний вид", "тема", "акцент", "черный", "чёрный", "волна", "оформление")) {
                item {
                    SectionTitle("Внешний вид и акцент")
                    Spacer(modifier = Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SettingIconBadge(icon = Icons.Default.DarkMode)
                            Spacer(modifier = Modifier.width(14.dp))
                            Column {
                                Text(
                                    text = "Тема",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Системная, светлая или тёмная",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeMode.entries.forEach { mode ->
                                Chip(
                                    label = mode.label,
                                    selected = state.themeMode == mode,
                                    onClick = { viewModel.setThemeMode(mode) },
                                )
                            }
                        }

                        DividerThin()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SettingIconBadge(icon = Icons.Default.Palette)
                            Spacer(modifier = Modifier.width(14.dp))
                            Column {
                                Text(
                                    text = "Акцент",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Цвет кнопок, выделения и прогресса",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(AccentPalette.entries) { palette ->
                                val preview = when (palette) {
                                    AccentPalette.MINT -> Color(0xFF4BF2A1)
                                    AccentPalette.LAVENDER -> Color(0xFFCCBFFF)
                                    AccentPalette.BLUE -> Color(0xFF83B8FF)
                                    AccentPalette.ORANGE -> Color(0xFFFFB86B)
                                    AccentPalette.PINK -> Color(0xFFFF9CC8)
                                    AccentPalette.SAND -> Color(0xFFE8D5A6)
                                }
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(
                                            if (state.accentPalette == palette) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerHigh
                                            },
                                        )
                                        .clickable { viewModel.setAccentPalette(palette) }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .background(preview),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(palette.label, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }

                    DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                    ToggleSettingRow(
                        icon = Icons.Default.DarkMode,
                        title = "Абсолютно чёрный фон",
                        subtitle = "Для OLED-экранов и максимальной экономии",
                        checked = state.pureBlack,
                        onCheckedChange = viewModel::setPureBlack,
                    )
                    DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                    ToggleSettingRow(
                        icon = Icons.Default.Waves,
                        title = "Волнистый ползунок",
                        subtitle = "Живая волна на прогресс-баре плеера",
                        checked = state.wavySeekBar,
                        onCheckedChange = viewModel::setWavySeekBar,
                    )
                }
            }

            if (matchesSection("подсказка", "справка", "помощь", "настройки")) {
                item {
                    ActionSettingRow(
                        icon = Icons.Default.Info,
                        title = "Подсказки по настройкам",
                        subtitle = "Что влияет на качество, источники и загрузки",
                        onClick = { showSettingsHints = true },
                    )
                }
            }

            // Section 1: Playback & Network
            if (matchesSection("воспроизведение", "сеть", "офлайн", "локальные", "файлы", "папк", "фон", "батаре", "автозапуск", "уведомл")) {
            item {
                SectionTitle("Воспроизведение и сеть")
                Spacer(modifier = Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
                        .background(MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    ToggleSettingRow(
                        icon = Icons.Default.WifiOff,
                        title = "Офлайн-режим",
                        subtitle = "Не использовать интернет, играть только скачанное",
                        checked = state.offlineMode,
                        onCheckedChange = viewModel::setOfflineMode,
                    )
                    DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                    ToggleSettingRow(
                        icon = Icons.Default.FolderOff,
                        title = "Локальные файлы устройства",
                        subtitle = "Показывать аудиофайлы из памяти телефона",
                        checked = state.showLocalDeviceMusic,
                        onCheckedChange = viewModel::setShowLocalDeviceMusic,
                    )
                    DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                    ToggleSettingRow(
                        icon = Icons.Default.Folder,
                        title = "Только выбранные папки",
                        subtitle = "Режим как в Noxio: игнорировать системную медиатеку",
                        checked = state.localFoldersOnly,
                        onCheckedChange = viewModel::setLocalFoldersOnly,
                    )
                    DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                    ActionSettingRow(
                        icon = Icons.Default.Folder,
                        title = "Импорт папок с музыкой",
                        subtitle = if (state.localFolders.isEmpty()) {
                            "Добавить папки через SAF с рекурсивным индексом"
                        } else {
                            "${state.localFolders.size} папк(и) · треки группируются по артистам и альбомам"
                        },
                        onClick = { folderPickerLauncher.launch(null) },
                    )
                    state.localFolders.forEach { folder ->
                        DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = folder.name,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                            )
                            TextButton(onClick = { viewModel.removeLocalFolder(folder.uri) }) {
                                Text("Убрать", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                    ActionSettingRow(
                        icon = Icons.Default.BatteryFull,
                        title = "Фоновая работа плеера",
                        subtitle = if (state.batteryOptimizationIgnored) {
                            "Оптимизация батареи отключена — плеер реже останавливается в фоне"
                        } else {
                            "Android может останавливать воспроизведение — отключите оптимизацию батареи"
                        },
                        badgeText = if (state.batteryOptimizationIgnored) "Разрешено" else "Ограничено",
                        onClick = viewModel::requestIgnoreBatteryOptimization,
                    )
                }
            }
            }

            // Section 1.5: Streaming quality & Yandex Music
            if (matchesSection("качество", "источники", "яндекс", "yandex", "deezer", "eclipse", "плагин", "стриминг", "поиск")) {
            item {
                SectionTitle("Качество и источники")
                Spacer(modifier = Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
                        .background(MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Качество стриминга",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Применяется к TIDAL/Monochrome, Яндекс Музыке и Deezer",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StreamQuality.entries.forEach { quality ->
                                Chip(
                                    label = quality.label,
                                    selected = state.streamQuality == quality,
                                    onClick = { viewModel.setStreamQuality(quality) },
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = state.streamQuality.hint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    DividerThin(modifier = Modifier.padding(horizontal = 16.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SettingIconBadge(icon = Icons.Default.MusicNote)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Яндекс Музыка",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = when {
                                    state.yandexToken.isBlank() -> "Не подключено · поиск и прослушивание"
                                    state.yandexChecking -> "Проверяем аккаунт…"
                                    state.yandexHasPlus == true ->
                                        state.yandexLogin?.let { "Подключено: $it · Плюс активен" }
                                            ?: "Яндекс Плюс активен"
                                    else -> state.yandexLogin?.let { "Подключено: $it" } ?: "Подключено"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        if (state.yandexChecking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(
                                        if (state.yandexHasPlus == true) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        },
                                    )
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = when {
                                        state.yandexToken.isBlank() -> "Выкл"
                                        state.yandexHasPlus == true -> "Plus"
                                        state.yandexHasPlus == false -> "OK"
                                        else -> "OK"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (state.yandexHasPlus == true) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }

                    DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                    ActionSettingRow(
                        icon = Icons.Default.Refresh,
                        title = "Войти по коду",
                        subtitle = "Откройте ya.ru/device и введите код",
                        onClick = {
                            showYandexDeviceDialog = true
                            viewModel.startYandexDeviceAuth()
                        },
                    )
                    DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                    ActionSettingRow(
                        icon = Icons.Default.Download,
                        title = "Вставить OAuth-токен",
                        subtitle = "Если у вас уже есть готовый токен",
                        onClick = {
                            yandexTokenInput = state.yandexToken
                            showYandexTokenDialog = true
                        },
                    )
                    if (state.yandexToken.isNotBlank()) {
                        DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                        ActionSettingRow(
                            icon = Icons.Default.Close,
                            title = "Отключить Яндекс Музыку",
                            subtitle = "Удалить сохранённый токен",
                            onClick = viewModel::clearYandexToken,
                        )
                    }

                    state.yandexError?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                        )
                    }

                    DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SettingIconBadge(icon = Icons.Default.MusicNote)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Deezer",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = if (state.deezerArl.isBlank()) {
                                    "Не подключено · поиск доступен без входа"
                                } else {
                                    "Подключено · полные треки"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { showDeezerLogin = true }) {
                            Text("Войти")
                        }
                    }
                    ActionSettingRow(
                        icon = Icons.Default.Download,
                        title = "Вставить ARL-cookie",
                        subtitle = "Резервный вход, если WebView не поймал cookie",
                        onClick = {
                            deezerTokenInput = state.deezerArl
                            showDeezerTokenDialog = true
                        },
                    )
                    if (state.deezerArl.isNotBlank()) {
                        DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                        ActionSettingRow(
                            icon = Icons.Default.Close,
                            title = "Отключить Deezer",
                            subtitle = "Удалить сохранённый ARL",
                            onClick = viewModel::clearDeezerArl,
                        )
                    }

                    DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                    val defaultSearchLabel = when (val defId = state.defaultSearchSource) {
                        null -> "Мультипоиск (все включённые)"
                        "video" -> "Видео"
                        else -> state.sourceSettings.firstOrNull { it.id == defId }?.title
                            ?: state.eclipsePlugins.firstOrNull { it.sourceId == defId }?.let { "Eclipse · ${it.name}" }
                            ?: "Мультипоиск (все включённые)"
                    }
                    ActionSettingRow(
                        icon = Icons.Default.Search,
                        title = "Источник поиска по умолчанию",
                        subtitle = defaultSearchLabel,
                        onClick = { showDefaultSearchDialog = true },
                    )

                    DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Источники для мультипоиска",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Мультипоиск ищет только по включённым источникам. Отключённые остаются в медиатеке.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        state.sourceSettings.forEach { source ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(ExpressiveCorners.Medium))
                                    .clickable {
                                        viewModel.setSourceEnabled(source.id, !source.enabled)
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = source.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(
                                    checked = source.enabled,
                                    onCheckedChange = { viewModel.setSourceEnabled(source.id, it) },
                                )
                            }
                        }

                        DividerThin(modifier = Modifier.padding(vertical = 12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Eclipse",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "Каждый установленный плагин работает как отдельный источник",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(
                                onClick = {
                                    eclipseUrlInput = ""
                                    viewModel.clearEclipseError()
                                    showAddEclipseDialog = true
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Добавить")
                            }
                        }
                        val eclipseConnected = !state.eclipseAccountToken.isNullOrBlank()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = if (eclipseConnected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (eclipseConnected) {
                                        "Eclipse-Only: аккаунт подключён"
                                    } else {
                                        "Eclipse-Only: вход в аккаунт"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = if (eclipseConnected) {
                                        state.eclipseAccountEmail ?: "Токен аккаунта Eclipse сохранён"
                                    } else {
                                        "Нужно для защищённых аддонов. Войдите в аккаунт Eclipse напрямую — " +
                                            "токен выдаст сервер Eclipse."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (eclipseConnected) {
                                TextButton(onClick = viewModel::signOutEclipse) {
                                    Text(
                                        text = "Выйти",
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                        if (!eclipseConnected) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Button(
                                    onClick = {
                                        viewModel.clearEclipseAuthError()
                                        eclipseAuthMode = EclipseAuthMode.LOGIN
                                        showEclipseAuthDialog = true
                                    },
                                ) {
                                    Text("Войти")
                                }
                                OutlinedButton(
                                    onClick = {
                                        openEclipseOAuth(context, EclipseOAuthProvider.DISCORD)
                                    },
                                ) {
                                    Text("Discord")
                                }
                                OutlinedButton(
                                    onClick = {
                                        openEclipseOAuth(context, EclipseOAuthProvider.GOOGLE)
                                    },
                                ) {
                                    Text("Google")
                                }
                            }
                            TextButton(
                                onClick = {
                                    eclipseTokenInput = ""
                                    showEclipseTokenDialog = true
                                },
                            ) {
                                Text("Вставить токен вручную")
                            }
                        }

                        if (state.eclipsePlugins.isEmpty()) {
                            Text(
                                text = "Плагины Eclipse не подключены. Нажмите «Добавить» и вставьте URL manifest.json.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 6.dp),
                            )
                        } else {
                            Spacer(modifier = Modifier.height(6.dp))
                            state.eclipsePlugins.forEach { plugin ->
                                val pluginEnabled = plugin.sourceId !in state.disabledSources
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .clip(RoundedCornerShape(ExpressiveCorners.Large))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Default.Extension,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = plugin.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "v${plugin.version} · ${plugin.baseUrl}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Switch(
                                            checked = pluginEnabled,
                                            onCheckedChange = { viewModel.setSourceEnabled(plugin.sourceId, it) },
                                        )
                                    }
                                    if (!plugin.description.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = plugin.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                    ) {
                                        if (plugin.settingsSchema.isNotEmpty()) {
                                            TextButton(onClick = { editingEclipsePlugin = plugin }) {
                                                Text("Настроить")
                                            }
                                        }
                                        TextButton(
                                            enabled = !state.eclipsePluginBusy,
                                            onClick = { viewModel.refreshEclipsePlugin(plugin.id) },
                                        ) {
                                            Text("Обновить")
                                        }
                                        TextButton(onClick = { pendingDeleteEclipse = plugin }) {
                                            Text("Удалить", color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                        DividerThin(modifier = Modifier.padding(vertical = 12.dp))
                        Text(
                            text = "Источники текстов песен",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Порядок зависит от источника трека: для Яндекса сначала Яндекс, затем LRCLIB.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        LyricsSource.entries.forEach { source ->
                            val enabled = source.id in state.lyricsSources
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(ExpressiveCorners.Medium))
                                    .clickable {
                                        viewModel.setLyricsSourceEnabled(source.id, !enabled)
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = source.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Switch(
                                    checked = enabled,
                                    onCheckedChange = { viewModel.setLyricsSourceEnabled(source.id, it) },
                                )
                            }
                        }
                    }
                }
            }
            }

            // Section 1.6: Downloads
            if (matchesSection("загрузки", "скачать", "качество", "папка", "очередь")) {
            item {
                SectionTitle("Загрузки")
                Spacer(modifier = Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
                        .background(MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Качество загрузок",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Перед загрузкой показываем реальные варианты источника: " +
                                "MP3 320, FLAC, AAC и конкретные разрешения видео.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Для видео приложение отдельно спросит: скачать звук или видеозапись со звуком.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                    ToggleSettingRow(
                        icon = Icons.Default.Download,
                        title = "Спрашивать качество",
                        subtitle = "Показывать выбор перед каждой загрузкой",
                        checked = state.askDownloadQuality,
                        onCheckedChange = viewModel::setAskDownloadQuality,
                    )
                    DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                    ToggleSettingRow(
                        icon = Icons.Default.GraphicEq,
                        title = "Многопоточная загрузка",
                        subtitle = "Эксперимент: несколько треков одновременно",
                        checked = state.parallelDownloads,
                        onCheckedChange = viewModel::setParallelDownloads,
                    )
                    DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                    ActionSettingRow(
                        icon = Icons.Default.Folder,
                        title = "Папка загрузок",
                        subtitle = "Music/${state.downloadFolder}",
                        onClick = {
                            downloadFolderInput = state.downloadFolder
                            showDownloadFolderDialog = true
                        },
                    )
                    DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                    ActionSettingRow(
                        icon = Icons.Default.QueueMusic,
                        title = "Очередь загрузок",
                        subtitle = when {
                            state.downloadsActiveCount > 0 ->
                                "${state.downloadsActiveCount} в процессе · ${state.downloadsCount} готово"
                            state.downloads.isNotEmpty() ->
                                "${state.downloads.size} в списке · ${state.downloadsCount} готово"
                            else -> "Пока пусто"
                        },
                        badgeText = state.downloads.size.toString(),
                        onClick = { showDownloadQueue = true },
                    )
                }
            }
            }

            if (matchesSection("таймер", "сон", "затухание", "встрях")) {
                item {
                    SectionTitle("Таймер сна")
                    Spacer(modifier = Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                    ) {
                        ToggleSettingRow(
                            icon = Icons.Default.Bedtime,
                            title = "Плавное затухание",
                            subtitle = "Последние 15 секунд звук мягко уходит в тишину",
                            checked = state.sleepFade,
                            onCheckedChange = viewModel::setSleepFade,
                        )
                        DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                        ToggleSettingRow(
                            icon = Icons.Default.Vibration,
                            title = "Встряхнуть, чтобы вернуть музыку",
                            subtitle = "После срабатывания таймера встряхните телефон",
                            checked = state.sleepShake,
                            onCheckedChange = viewModel::setSleepShake,
                        )
                    }
                }
            }

            // Section 1.6: Sound & Equalizer
            if (matchesSection("звук", "эквалайзер", "бас", "пресет")) {
            item {
                SectionTitle("Звук и эквалайзер")
                Spacer(modifier = Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(vertical = 16.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Эквалайзер",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = if (state.eqEnabled) "Включён" else "Выключен по умолчанию",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.eqEnabled,
                            onCheckedChange = viewModel::setEqEnabled,
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Пресеты",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(EqPreset.entries) { preset ->
                            Chip(
                                label = preset.label,
                                selected = state.eqPreset == preset,
                                onClick = { viewModel.setEqPreset(preset) },
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    val bandLabels = listOf("60 Гц", "230 Гц", "1 кГц", "3.6 кГц", "14 кГц")
                    bandLabels.forEachIndexed { index, label ->
                        val level = state.eqBands.getOrElse(index) { 0 }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = String.format(java.util.Locale.US, "%+.1f дБ", level / 100f),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (level == 0) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.primary,
                            )
                        }
                        Slider(
                            value = level.toFloat(),
                            onValueChange = { viewModel.setEqBand(index, it.toInt()) },
                            valueRange = -1200f..1200f,
                            steps = 47,
                            enabled = state.eqEnabled,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                        )
                    }
                    TextButton(
                        onClick = {
                            viewModel.setEqPreset(EqPreset.FLAT)
                        },
                        modifier = Modifier.padding(horizontal = 8.dp),
                    ) {
                        Text("Сбросить полосы")
                    }
                }
            }
            }

            // Section 2: Storage & Data
            if (matchesSection("память", "данные", "кэш", "дизлайк", "статистика", "сброс")) {
            item {
                SectionTitle("Память и данные")
                Spacer(modifier = Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
                        .background(MaterialTheme.colorScheme.surfaceContainer),
                ) {
                    ActionSettingRow(
                        icon = Icons.Default.CleaningServices,
                        title = "Очистить кэш",
                        subtitle = "Кэш изображений, обновления и тексты",
                        badgeText = formatBytes(state.cacheSizeBytes),
                        onClick = viewModel::clearCache,
                    )
                    DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                    ActionSettingRow(
                        icon = Icons.Default.ThumbDownOffAlt,
                        title = "Очистить дизлайки",
                        subtitle = "Вернуть скрытые треки обратно в «Мою волну»",
                        badgeText = if (state.dislikedCount > 0) "${state.dislikedCount}" else "Пусто",
                        onClick = viewModel::clearDislikes,
                    )
                    DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                    ActionSettingRow(
                        icon = Icons.Default.Refresh,
                        title = "Сбросить статистику",
                        subtitle = "Обнулить историю прослушиваний и топы",
                        onClick = { confirmResetStats = true },
                    )
                }
            }
            }

            if (matchesSection("резервная", "копия", "backup", "восстановить", "экспорт", "импорт")) {
                item {
                    SectionTitle("Резервная копия")
                    Spacer(modifier = Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                    ) {
                        ActionSettingRow(
                            icon = Icons.Default.Backup,
                            title = "Сохранить копию",
                            subtitle = "Настройки, треки, избранное и плейлисты в ZIP",
                            badgeText = state.lastBackupAt?.let(::formatBackupTime),
                            onClick = {
                                exportBackupLauncher.launch("Expressive-backup.zip")
                            },
                        )
                        DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                        ActionSettingRow(
                            icon = Icons.Default.Restore,
                            title = "Восстановить из копии",
                            subtitle = "Заменить текущие плейлисты и избранное данными из архива",
                            onClick = {
                                importBackupLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                            },
                        )
                        DividerThin(modifier = Modifier.padding(horizontal = 16.dp))
                        ToggleSettingRow(
                            icon = Icons.Default.Backup,
                            title = "Автоматическая копия",
                            subtitle = "Раз в сутки при запуске, последние 3 файла",
                            checked = state.autoBackup,
                            onCheckedChange = viewModel::setAutoBackup,
                        )
                        if (state.backupInProgress) {
                            WavyProgressIndicator(
                                progress = 0.65f,
                                isAnimating = true,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }

            // Section 3: App & Updates
            if (matchesSection("обновление", "приложение", "версия", "github")) {
            item {
                SectionTitle("Обновление и приложение")
                Spacer(modifier = Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .clickable(enabled = !state.checkingUpdate && state.updateProgress == null) {
                            if (state.availableUpdate != null) viewModel.installUpdate()
                            else viewModel.checkForUpdates()
                        }
                        .padding(16.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SettingIconBadge(icon = Icons.Default.SystemUpdate)
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.availableUpdate?.let { "Установить v${it.version}" }
                                    ?: "Проверить обновления",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = when {
                                    state.updateProgress != null -> "Скачиваем APK… ${(state.updateProgress!! * 100).toInt()}%"
                                    state.checkingUpdate -> "Проверяем GitHub Releases…"
                                    state.availableUpdate != null -> "Нажмите для установки новой версии"
                                    else -> "Установлена версия v${state.appVersion}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        if (state.checkingUpdate) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = if (state.availableUpdate != null) "Обновить" else "v${state.appVersion}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                    if (state.updateProgress != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        WavyProgressIndicator(
                            progress = state.updateProgress!!,
                            isAnimating = true,
                            activeColor = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                    }
                }
            }
            }
        } else {
            // TAB 2: Rich Listening Statistics Dashboard
            item {
                HeroStatsCard(
                    totalListenMs = state.stats.totalListenMs,
                    totalPlays = state.stats.totalPlays,
                    uniqueTracks = state.stats.uniqueTracks,
                    uniqueArtists = state.stats.uniqueArtists,
                )
            }

            item {
                SectionTitle("Медиатека")
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MiniStatTile(
                        icon = Icons.Default.Favorite,
                        value = state.favoritesCount.toString(),
                        label = "Любимые",
                        modifier = Modifier.weight(1f),
                    )
                    MiniStatTile(
                        icon = Icons.Default.Download,
                        value = state.downloadsCount.toString(),
                        label = "Скачано",
                        modifier = Modifier.weight(1f),
                    )
                    MiniStatTile(
                        icon = Icons.Default.QueueMusic,
                        value = state.playlistsCount.toString(),
                        label = "Плейлисты",
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (state.stats.totalPlays == 0) {
                item {
                    EmptyState(
                        icon = Icons.Default.GraphicEq,
                        title = "Пока нет статистики",
                        subtitle = "Включайте любимые треки — здесь появятся топ исполнителей, любимые песни и время с музыкой.",
                    )
                }
            } else {
                if (state.stats.topArtists.isNotEmpty()) {
                    item {
                        TopArtistsCard(
                            artists = state.stats.topArtists,
                            onArtistClick = onArtistClick,
                        )
                    }
                }
                if (state.stats.topTracks.isNotEmpty()) {
                    item {
                        TopTracksCard(tracks = state.stats.topTracks)
                    }
                }
            }
        }
        }
    }

    if (confirmResetStats) {
        ConfirmDialog(
            title = "Сбросить статистику?",
            message = "Счётчик прослушиваний, время с музыкой и топы артистов и треков будут очищены.",
            onConfirm = viewModel::resetStats,
            onDismiss = { confirmResetStats = false },
        )
    }

    if (showYandexTokenDialog) {
        AlertDialog(
            onDismissRequest = { showYandexTokenDialog = false },
            title = { Text("OAuth-токен Яндекса") },
            text = {
                Column {
                    Text(
                        text = "Вставьте токен из Яндекс Музыки, чтобы подключить аккаунт и открыть доступ к его настройкам.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = yandexTokenInput,
                        onValueChange = { yandexTokenInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Токен") },
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.setYandexToken(yandexTokenInput)
                        showYandexTokenDialog = false
                    },
                    enabled = yandexTokenInput.isNotBlank(),
                ) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showYandexTokenDialog = false }) {
                    Text("Отмена")
                }
            },
        )
    }

    if (showYandexDeviceDialog) {
        AlertDialog(
            onDismissRequest = {
                showYandexDeviceDialog = false
                viewModel.cancelYandexDeviceAuth()
            },
            title = { Text("Вход в Яндекс Музыку") },
            text = {
                val code = state.yandexDeviceCode
                Column {
                    if (code == null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("Получаем код…")
                        }
                    } else {
                        Text(
                            text = "Откройте ${code.verificationUrl} и введите код:",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = code.userCode,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Ожидаем подтверждение…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showYandexDeviceDialog = false
                        viewModel.cancelYandexDeviceAuth()
                    },
                ) {
                    Text("Отмена")
                }
            },
        )
    }

    if (showDeezerLogin) {
        DeezerLoginDialog(
            onArl = { arl ->
                viewModel.setDeezerArl(arl)
                showDeezerLogin = false
            },
            onDismiss = { showDeezerLogin = false },
        )
    }

    if (showDeezerTokenDialog) {
        TokenInputDialog(
            title = "ARL-cookie Deezer",
            label = "arl",
            value = deezerTokenInput,
            onValueChange = { deezerTokenInput = it },
            onConfirm = {
                viewModel.setDeezerArl(deezerTokenInput)
                showDeezerTokenDialog = false
            },
            onDismiss = { showDeezerTokenDialog = false },
        )
    }

    if (showEclipseTokenDialog) {
        TokenInputDialog(
            title = "Токен аккаунта Eclipse",
            label = "eclipse_token",
            value = eclipseTokenInput,
            onValueChange = { eclipseTokenInput = it },
            onConfirm = {
                viewModel.setEclipseAccountToken(eclipseTokenInput)
                showEclipseTokenDialog = false
            },
            onDismiss = { showEclipseTokenDialog = false },
        )
    }

    if (showEclipseAuthDialog) {
        EclipseAuthDialog(
            mode = eclipseAuthMode,
            email = eclipseAuthEmail,
            password = eclipseAuthPassword,
            name = eclipseAuthName,
            busy = state.eclipseAuthBusy,
            error = state.eclipseAuthError,
            onEmailChange = { eclipseAuthEmail = it },
            onPasswordChange = { eclipseAuthPassword = it },
            onNameChange = { eclipseAuthName = it },
            onToggleMode = {
                eclipseAuthMode = if (eclipseAuthMode == EclipseAuthMode.LOGIN) {
                    EclipseAuthMode.REGISTER
                } else {
                    EclipseAuthMode.LOGIN
                }
                viewModel.clearEclipseAuthError()
            },
            onSubmit = {
                if (eclipseAuthMode == EclipseAuthMode.LOGIN) {
                    viewModel.signInEclipse(eclipseAuthEmail, eclipseAuthPassword) {
                        eclipseAuthPassword = ""
                        showEclipseAuthDialog = false
                    }
                } else {
                    viewModel.registerEclipse(eclipseAuthName, eclipseAuthEmail, eclipseAuthPassword) {
                        eclipseAuthPassword = ""
                        showEclipseAuthDialog = false
                    }
                }
            },
            onDismiss = {
                if (!state.eclipseAuthBusy) {
                    showEclipseAuthDialog = false
                    viewModel.clearEclipseAuthError()
                }
            },
        )
    }

    if (showDefaultSearchDialog) {
        DefaultSearchSourceDialog(
            selectedId = state.defaultSearchSource,
            builtInSources = state.sourceSettings,
            eclipsePlugins = state.eclipsePlugins,
            disabledSources = state.disabledSources,
            onSelect = { sourceId ->
                viewModel.setDefaultSearchSource(sourceId)
                showDefaultSearchDialog = false
            },
            onDismiss = { showDefaultSearchDialog = false },
        )
    }

    if (showAddEclipseDialog) {
        AlertDialog(
            onDismissRequest = {
                if (!state.eclipsePluginBusy) showAddEclipseDialog = false
            },
            shape = RoundedCornerShape(ExpressiveCorners.ExtraLarge),
            title = { Text("Добавить плагин Eclipse") },
            text = {
                Column {
                    Text(
                        text = "Вставьте URL manifest.json или адрес сервера плагина Eclipse.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = eclipseUrlInput,
                        onValueChange = { eclipseUrlInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("URL manifest.json") },
                        placeholder = { Text("https://example.com/manifest.json") },
                    )
                    state.eclipsePluginError?.let { err ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (state.eclipsePluginBusy) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Проверяем манифест…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = eclipseUrlInput.isNotBlank() && !state.eclipsePluginBusy,
                    onClick = {
                        viewModel.addEclipsePlugin(eclipseUrlInput) {
                            showAddEclipseDialog = false
                        }
                    },
                ) {
                    Text("Подключить")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !state.eclipsePluginBusy,
                    onClick = { showAddEclipseDialog = false },
                ) {
                    Text("Отмена")
                }
            },
        )
    }

    editingEclipsePlugin?.let { plugin ->
        EclipsePluginSettingsDialog(
            plugin = plugin,
            onSave = { values ->
                viewModel.updateEclipsePluginSettings(plugin.id, values)
                editingEclipsePlugin = null
            },
            onDismiss = { editingEclipsePlugin = null },
        )
    }

    pendingDeleteEclipse?.let { plugin ->
        ConfirmDialog(
            title = "Удалить плагин Eclipse?",
            message = "Источник «${plugin.name}» будет удалён из списка источников и поиска.",
            onConfirm = {
                viewModel.removeEclipsePlugin(plugin.id)
                pendingDeleteEclipse = null
            },
            onDismiss = { pendingDeleteEclipse = null },
        )
    }

    if (showDownloadQueue) {
        DownloadQueueDialog(
            downloads = state.downloads,
            onDismiss = { showDownloadQueue = false },
            onRetry = viewModel::retryDownload,
            onCancel = viewModel::cancelDownload,
            onRemove = viewModel::removeDownload,
            onRetryAll = viewModel::retryAllFailed,
            onCancelAll = viewModel::cancelAllDownloads,
        )
    }

    if (showDownloadFolderDialog) {
        AlertDialog(
            onDismissRequest = { showDownloadFolderDialog = false },
            shape = RoundedCornerShape(ExpressiveCorners.ExtraLarge),
            title = { Text("Папка загрузок") },
            text = {
                Column {
                    Text(
                        text = "Файлы сохраняются в Music/<папка>. Спецсимволы в названии будут заменены.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = downloadFolderInput,
                        onValueChange = { downloadFolderInput = it },
                        singleLine = true,
                        label = { Text("Название папки") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.setDownloadFolder(downloadFolderInput)
                        showDownloadFolderDialog = false
                    },
                    enabled = downloadFolderInput.isNotBlank(),
                ) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDownloadFolderDialog = false }) { Text("Отмена") }
            },
        )
    }

    if (showSettingsHints) {
        AlertDialog(
            onDismissRequest = { showSettingsHints = false },
            shape = RoundedCornerShape(ExpressiveCorners.ExtraLarge),
            title = { Text("Подсказки") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Поиск в настройках фильтрует разделы по словам: тема, качество, загрузки, таймер.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Качество стриминга влияет на онлайн-поток, а качество загрузок — на сохранённые файлы.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Отключённый источник пропадает из общего поиска, но скачанные треки и медиатека остаются.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Резервная копия — ZIP с backup.json: настройки, треки, избранное и плейлисты.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showSettingsHints = false }) { Text("Понятно") }
            },
        )
    }
}

@Composable
fun DownloadQueueDialog(
    downloads: List<DownloadEntity>,
    onDismiss: () -> Unit,
    onRetry: (String) -> Unit,
    onCancel: (String) -> Unit,
    onRemove: (String) -> Unit,
    onRetryAll: () -> Unit,
    onCancelAll: () -> Unit,
) {
    val hasFailed = downloads.any { it.status == DownloadEntity.STATUS_FAILED }
    val hasActive = downloads.any {
        it.status == DownloadEntity.STATUS_QUEUED || it.status == DownloadEntity.STATUS_RUNNING
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(ExpressiveCorners.ExtraLarge),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Column {
                Text(
                    text = "Очередь загрузок",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Black,
                )
                Text(
                    text = "Можно отменить, повторить или удалить файл",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            if (downloads.isEmpty()) {
                Text(
                    text = "Пока ничего не скачивается. Нажмите ↓ у трека — и он появится здесь.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(downloads, key = { it.trackId }) { row ->
                        DownloadQueueRow(
                            row = row,
                            onRetry = { onRetry(row.trackId) },
                            onCancel = { onCancel(row.trackId) },
                            onRemove = { onRemove(row.trackId) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasFailed) {
                    TextButton(onClick = onRetryAll) { Text("Повторить все") }
                }
                if (hasActive) {
                    TextButton(onClick = onCancelAll) { Text("Отменить все") }
                }
                TextButton(onClick = onDismiss) { Text("Закрыть") }
            }
        },
    )
}

@Composable
private fun DownloadQueueRow(
    row: DownloadEntity,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
) {
    val active = row.status == DownloadEntity.STATUS_QUEUED ||
        row.status == DownloadEntity.STATUS_RUNNING
    val statusText = when (row.status) {
        DownloadEntity.STATUS_QUEUED -> "В очереди"
        DownloadEntity.STATUS_RUNNING -> if (row.progress > 0) "Скачиваем… ${row.progress}%" else "Скачиваем…"
        DownloadEntity.STATUS_DONE -> "Готово"
        DownloadEntity.STATUS_FAILED -> row.error ?: "Ошибка загрузки"
        else -> row.status
    }
    val statusColor = when (row.status) {
        DownloadEntity.STATUS_FAILED -> MaterialTheme.colorScheme.error
        DownloadEntity.STATUS_DONE -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ExpressiveCorners.Large))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = row.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelSmall,
                color = statusColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.status == DownloadEntity.STATUS_RUNNING ||
                row.status == DownloadEntity.STATUS_QUEUED
            ) {
                Spacer(modifier = Modifier.height(6.dp))
                WavyProgressIndicator(
                    progress = row.progress.coerceIn(0, 100) / 100f,
                    isAnimating = true,
                    activeColor = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainer,
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        when {
            active -> IconButton(onClick = onCancel) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Отменить",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            row.status == DownloadEntity.STATUS_FAILED -> IconButton(onClick = onRetry) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Повторить",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            else -> IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Удалить",
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun HeroStatsCard(
    totalListenMs: Long,
    totalPlays: Int,
    uniqueTracks: Int,
    uniqueArtists: Int,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(20.dp),
    ) {
        Text(
            text = "Время с музыкой",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = formatListenTime(totalListenMs),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(ExpressiveCorners.Large))
                .background(MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.08f))
                .padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            HeroMetric(value = totalPlays.toString(), label = "Прослушиваний")
            HeroMetric(value = uniqueTracks.toString(), label = "Треков")
            HeroMetric(value = uniqueArtists.toString(), label = "Артистов")
        }
    }
}

@Composable
private fun HeroMetric(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.76f),
        )
    }
}

@Composable
private fun TopArtistsCard(
    artists: List<Pair<String, Int>>,
    onArtistClick: (String) -> Unit,
) {
    val maxCount = artists.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Топ исполнителей",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.ExtraBold,
        )
        artists.forEachIndexed { idx, (artist, count) ->
            val fraction = (count.toFloat() / maxCount.toFloat()).coerceIn(0.08f, 1f)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(ExpressiveCorners.Medium))
                    .clickable { onArtistClick(artist) }
                    .padding(vertical = 4.dp, horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RankBadge(rank = idx + 1)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = artist,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "$count просл.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ProportionBar(
                    fraction = fraction,
                    fillColor = if (idx == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                )
            }
        }
    }
}

@Composable
private fun TopTracksCard(tracks: List<TrackStat>) {
    val maxCount = tracks.maxOfOrNull { it.plays }?.coerceAtLeast(1) ?: 1
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "Любимые треки по прослушиваниям",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.ExtraBold,
        )
        tracks.forEachIndexed { idx, stat ->
            val fraction = (stat.plays.toFloat() / maxCount.toFloat()).coerceIn(0.08f, 1f)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RankBadge(rank = idx + 1)
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stat.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (stat.artist.isNotBlank()) {
                            Text(
                                text = stat.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${stat.plays}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                ProportionBar(
                    fraction = fraction,
                    fillColor = if (idx == 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary.copy(alpha = 0.78f),
                )
            }
        }
    }
}

@Composable
private fun RankBadge(rank: Int) {
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(
                if (rank == 1) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = rank.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = if (rank == 1) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ProportionBar(fraction: Float, fillColor: Color) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(fillColor),
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.ExtraBold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun TokenInputDialog(
    title: String,
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(ExpressiveCorners.ExtraLarge),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(label) },
                shape = RoundedCornerShape(ExpressiveCorners.Medium),
            )
        },
        confirmButton = {
            Button(onClick = onConfirm, enabled = value.isNotBlank()) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
private fun EclipseAuthDialog(
    mode: EclipseAuthMode,
    email: String,
    password: String,
    name: String,
    busy: Boolean,
    error: String?,
    onEmailChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onNameChange: (String) -> Unit,
    onToggleMode: () -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val canSubmit = !busy &&
        email.isNotBlank() &&
        password.isNotBlank() &&
        (mode == EclipseAuthMode.LOGIN || name.isNotBlank())
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        shape = RoundedCornerShape(ExpressiveCorners.ExtraLarge),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(if (mode == EclipseAuthMode.LOGIN) "Вход в Eclipse" else "Аккаунт Eclipse")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (mode == EclipseAuthMode.LOGIN) {
                        "Войдите в аккаунт Eclipse, чтобы защищённые аддоны принимали запросы приложения."
                    } else {
                        "Создайте аккаунт Eclipse. После регистрации токен сохранится автоматически."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (mode == EclipseAuthMode.REGISTER) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = onNameChange,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        enabled = !busy,
                        label = { Text("Имя") },
                        shape = RoundedCornerShape(ExpressiveCorners.Medium),
                    )
                }
                OutlinedTextField(
                    value = email,
                    onValueChange = onEmailChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !busy,
                    label = { Text("Email") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    shape = RoundedCornerShape(ExpressiveCorners.Medium),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = onPasswordChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !busy,
                    label = { Text("Пароль") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    shape = RoundedCornerShape(ExpressiveCorners.Medium),
                )
                if (!error.isNullOrBlank()) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                TextButton(onClick = onToggleMode, enabled = !busy) {
                    Text(
                        if (mode == EclipseAuthMode.LOGIN) {
                            "Создать аккаунт"
                        } else {
                            "У меня уже есть аккаунт"
                        },
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onSubmit, enabled = canSubmit) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(if (mode == EclipseAuthMode.LOGIN) "Войти" else "Создать")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Отмена") }
        },
    )
}

private fun openEclipseOAuth(context: Context, provider: EclipseOAuthProvider) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(EclipseAuth.oauthUrl(provider)))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
        .onFailure {
            Toast.makeText(
                context,
                "Не удалось открыть браузер для входа в Eclipse",
                Toast.LENGTH_SHORT,
            ).show()
        }
}

@Composable
private fun SettingIconBadge(icon: ImageVector) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(ExpressiveCorners.Medium))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun MiniStatTile(
    icon: ImageVector,
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(ExpressiveCorners.LargeIncreased))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Black,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ToggleSettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingIconBadge(icon = icon)
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ActionSettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    badgeText: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingIconBadge(icon = icon)
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (badgeText != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun formatBackupTime(timestamp: Long): String {
    return java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date(timestamp))
}

private fun formatListenTime(ms: Long): String {
    val totalMin = (ms / 60_000L).coerceAtLeast(0L)
    val hours = totalMin / 60
    val mins = totalMin % 60
    return if (hours > 0) "${hours}ч ${mins}м" else "${mins} мин"
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "Пусто"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "${kb.toInt().coerceAtLeast(1)} КБ"
    val mb = kb / 1024.0
    return String.format("%.1f МБ", mb)
}

@Composable
private fun DefaultSearchSourceDialog(
    selectedId: String?,
    builtInSources: List<SourceSetting>,
    eclipsePlugins: List<EclipsePluginConfig>,
    disabledSources: Set<String>,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(ExpressiveCorners.ExtraLarge),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text("Источник поиска по умолчанию") },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 440.dp)) {
                item {
                    DefaultSourceOptionRow(
                        label = "Мультипоиск (все включённые)",
                        selected = selectedId == null,
                        onClick = { onSelect(null) },
                    )
                    DefaultSourceOptionRow(
                        label = "Видео (YouTube)",
                        selected = selectedId == "video",
                        onClick = { onSelect("video") },
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Основные источники",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
                items(builtInSources.filter { it.enabled }, key = { it.id }) { source ->
                    DefaultSourceOptionRow(
                        label = source.title,
                        selected = selectedId == source.id,
                        onClick = { onSelect(source.id) },
                    )
                }
                val enabledPlugins = eclipsePlugins.filter { it.sourceId !in disabledSources }
                if (enabledPlugins.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Eclipse",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                    items(enabledPlugins, key = { it.sourceId }) { plugin ->
                        DefaultSourceOptionRow(
                            label = plugin.name,
                            selected = selectedId == plugin.sourceId,
                            onClick = { onSelect(plugin.sourceId) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        },
    )
}

@Composable
private fun DefaultSourceOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ExpressiveCorners.Medium))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EclipsePluginSettingsDialog(
    plugin: EclipsePluginConfig,
    onSave: (Map<String, String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var values by remember(plugin.id) {
        mutableStateOf(
            plugin.settingsSchema.associate { field ->
                field.key to (plugin.userSettings[field.key] ?: field.defaultValue)
            },
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(ExpressiveCorners.ExtraLarge),
        title = { Text("Настройки: ${plugin.name}") },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(plugin.settingsSchema, key = { it.key }) { field ->
                    OutlinedTextField(
                        value = values[field.key].orEmpty(),
                        onValueChange = { next ->
                            values = values + (field.key to next)
                        },
                        label = { Text(field.label) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(values) }) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}
