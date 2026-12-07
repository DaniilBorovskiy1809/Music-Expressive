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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import com.expressive.music.data.repo.TrackStat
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

            // Section 1.5: Sound & Equalizer (Spotify / Yandex Music signature)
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
                        subtitle = "Обложки, тексты и временные файлы",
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
