package com.expressive.music.ui.settings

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.ThumbDownOffAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expressive.music.data.db.DownloadEntity
import com.expressive.music.data.repo.TrackStat
import com.expressive.music.data.source.StreamQuality
import com.expressive.music.playback.EqPreset
import com.expressive.music.ui.components.Chip
import com.expressive.music.ui.components.ConfirmDialog
import com.expressive.music.ui.components.ConnectedButtonGroup
import com.expressive.music.ui.components.ConnectedGroupItem
import com.expressive.music.ui.components.DividerThin
import com.expressive.music.ui.components.EmptyState
import com.expressive.music.ui.components.WavyProgressIndicator
import com.expressive.music.ui.theme.ExpressiveCorners
import com.expressive.music.ui.theme.HeroCookieShape

private enum class SettingsTab { SETTINGS, STATS }

@Composable
fun SettingsScreen(
    onArtistClick: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var activeTab by remember { mutableStateOf(SettingsTab.SETTINGS) }
    var confirmResetStats by remember { mutableStateOf(false) }
    var showYandexTokenDialog by remember { mutableStateOf(false) }
    var yandexTokenInput by remember { mutableStateOf("") }
    var showYandexDeviceDialog by remember { mutableStateOf(false) }
    var showDownloadQueue by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(state.yandexToken) {
        if (state.yandexToken.isNotBlank()) {
            showYandexDeviceDialog = false
            showYandexTokenDialog = false
        }
    }

    val tabItems = remember {
        listOf(
            ConnectedGroupItem(SettingsTab.SETTINGS.name, "Настройки", Icons.Default.Tune),
            ConnectedGroupItem(SettingsTab.STATS.name, "Статистика", Icons.Default.BarChart),
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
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
            // Section 1: Playback & Network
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
                }
            }

            // Section 1.5: Streaming quality & Yandex Music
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
                            text = "Применяется к TIDAL/Monochrome и Яндекс Музыке",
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
                                    state.yandexToken.isBlank() -> "Не подключено · только 30-сек превью"
                                    state.yandexChecking -> "Проверяем аккаунт…"
                                    state.yandexHasPlus == true ->
                                        state.yandexLogin?.let { "Подключено: $it · Плюс активен" }
                                            ?: "Яндекс Плюс активен"
                                    state.yandexHasPlus == false ->
                                        state.yandexLogin?.let { "Подключено: $it · без Плюса" }
                                            ?: "Подключено · без Плюса"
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
                                        state.yandexHasPlus == false -> "30 сек"
                                        else -> "?"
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

                    if (state.yandexToken.isBlank() || state.yandexHasPlus == false) {
                        Text(
                            text = "Без Яндекс Плюса доступны только 30-секундные отрывки.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                        )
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
                }
            }

            // Section 1.6: Downloads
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
                            text = "Для Яндекс Музыки и TIDAL/Monochrome",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StreamQuality.entries.forEach { quality ->
                                Chip(
                                    label = quality.label,
                                    selected = state.downloadQuality == quality,
                                    onClick = { viewModel.setDownloadQuality(quality) },
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = state.downloadQuality.hint,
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

            // Section 1.6: Sound & Equalizer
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
                    Text(
                        text = "Пресет эквалайзера",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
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
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Усиление баса (Bass Boost)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "${state.bassBoostPercent}%",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Slider(
                        value = state.bassBoostPercent.toFloat(),
                        onValueChange = { viewModel.setBassBoostPercent(it.toInt()) },
                        valueRange = 0f..100f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                    )
                }
            }

            // Section 2: Storage & Data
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

            // Section 3: App & Updates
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
                        text = "Вставьте токен из Яндекс Музыки. Без Плюса источник отдаёт только 30-секундные отрывки.",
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
}

@Composable
private fun DownloadQueueDialog(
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
            if (row.status == DownloadEntity.STATUS_RUNNING && row.progress > 0) {
                Spacer(modifier = Modifier.height(6.dp))
                WavyProgressIndicator(
                    progress = row.progress / 100f,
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
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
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
