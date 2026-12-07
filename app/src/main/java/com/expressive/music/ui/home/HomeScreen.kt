package com.expressive.music.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Track
import com.expressive.music.ui.components.Artwork
import com.expressive.music.ui.components.Chip
import com.expressive.music.ui.components.EmptyState
import com.expressive.music.ui.components.SectionHeader
import com.expressive.music.ui.components.WavyProgressIndicator
import com.expressive.music.ui.theme.ExpressiveCorners
import com.expressive.music.ui.theme.ExpressiveMotion
import com.expressive.music.ui.theme.HeroCookieShape

@Composable
fun HomeScreen(
    onAlbumClick: (Album) -> Unit,
    onRoute: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HomeViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    if (state.loading && state.recent.isEmpty() && state.albums.isEmpty()) {
        Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        // Editorial top header + M3 Expressive pill toggle
        item {
            val offlineBg by animateColorAsState(
                targetValue = if (state.offlineMode) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                animationSpec = ExpressiveMotion.fastEffects(),
                label = "offlineBg",
            )
            val offlineFg by animateColorAsState(
                targetValue = if (state.offlineMode) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                animationSpec = ExpressiveMotion.fastEffects(),
                label = "offlineFg",
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 16.dp, top = 20.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.offlineMode) "Офлайн-режим" else "Для вас",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (state.offlineMode) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Text(
                        text = "Expressive",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 40.dp)
                        .clip(CircleShape)
                        .background(offlineBg)
                        .clickable { viewModel.toggleOfflineMode() }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = if (state.offlineMode) Icons.Default.WifiOff else Icons.Default.Wifi,
                        contentDescription = "Офлайн-режим",
                        tint = offlineFg,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (state.offlineMode) "Офлайн" else "В сети",
                        style = MaterialTheme.typography.labelLarge,
                        color = offlineFg,
                    )
                }
            }
        }

        // Update banner with WavyProgressIndicator
        state.availableUpdate?.let { update ->
            item {
                UpdateBanner(
                    version = update.version,
                    progress = state.updateProgress,
                    onInstall = { viewModel.installUpdate() },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
        }

        // Hero «Моя волна» card (32dp ExtraLargeIncreased, isolated 7-sided cookie play emblem)
        item {
            MyWaveHeroCard(
                mood = state.waveMood,
                loading = state.waveLoading,
                onPlayWave = { viewModel.startMyWave(state.waveMood) },
                onSelectMood = { mood ->
                    viewModel.selectMood(mood)
                    viewModel.startMyWave(mood)
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        // Tonal «Для вас» bento row
        item {
            Spacer(modifier = Modifier.height(8.dp))
            ForYouRow(
                hasDailyMix = state.dailyMix.isNotEmpty(),
                hasFavorites = state.favorites.isNotEmpty(),
                onDailyMix = {
                    if (state.dailyMix.isNotEmpty()) viewModel.play(state.dailyMix, 0, shuffle = true)
                    else viewModel.startMyWave(WaveMood.DEFAULT)
                },
                onFavoritesShuffle = {
                    if (state.favorites.isNotEmpty()) viewModel.play(state.favorites, 0, shuffle = true)
                    else onRoute("library:0")
                },
                onDiscovery = { viewModel.startMyWave(WaveMood.DISCOVERY) },
                onNightWave = { viewModel.startMyWave(WaveMood.NIGHT) },
            )
        }

        // Quick shortcuts
        item {
            Spacer(modifier = Modifier.height(14.dp))
            QuickTiles(
                modifier = Modifier.padding(horizontal = 16.dp),
                onRoute = onRoute,
            )
        }

        // Continue listening card
        state.lastPlayed?.let { last ->
            item {
                ContinueCard(
                    track = last,
                    onClick = { viewModel.play(listOf(last)) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }
        }

        if (state.error != null) {
            item {
                Text(
                    text = state.error ?: "",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
        }

        if (state.recent.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Недавно слушали",
                    actionLabel = "Все",
                    onAction = { onRoute("library") },
                )
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(state.recent, key = { "recent:${it.id}" }) { track ->
                        TrackCard(
                            track = track,
                            onClick = { viewModel.play(state.recent, state.recent.indexOf(track)) },
                        )
                    }
                }
            }
        }

        if (state.favorites.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Любимые треки",
                    actionLabel = "Все",
                    onAction = { onRoute("library:0") },
                )
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(state.favorites, key = { "fav:${it.id}" }) { track ->
                        TrackCard(
                            track = track,
                            onClick = { viewModel.play(state.favorites, state.favorites.indexOf(track)) },
                        )
                    }
                }
            }
        }

        if (state.albums.isNotEmpty()) {
            item { SectionHeader(title = "Альбомы") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(state.albums, key = { "album:${it.key}" }) { album ->
                        AlbumCard(album = album, onClick = { onAlbumClick(album) })
                    }
                }
            }
        }

        if (state.recent.isEmpty() && state.albums.isEmpty() && state.favorites.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Default.AutoAwesome,
                    title = "Запустите «Мою волну»",
                    subtitle = "Нажмите на кнопку выше или найдите любимых артистов во вкладке «Поиск».",
                )
            }
        }
    }
}

@Composable
private fun UpdateBanner(
    version: String,
    progress: Float?,
    onInstall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ExpressiveCorners.LargeIncreased))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .clickable(enabled = progress == null, onClick = onInstall)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.SystemUpdate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Доступно обновление $version",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = if (progress != null) "Скачиваем APK… ${(progress * 100).toInt()}%"
                    else "Нажмите, чтобы установить",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                )
            }
        }
        if (progress != null) {
            Spacer(modifier = Modifier.height(10.dp))
            WavyProgressIndicator(
                progress = progress,
                isAnimating = true,
                activeColor = MaterialTheme.colorScheme.onPrimaryContainer,
                trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.22f),
            )
        }
    }
}

@Composable
private fun MyWaveHeroCard(
    mood: WaveMood,
    loading: Boolean,
    onPlayWave: () -> Unit,
    onSelectMood: (WaveMood) -> Unit,
    modifier: Modifier = Modifier,
) {
    val moodAccent by animateColorAsState(
        targetValue = Color(mood.accentHex),
        animationSpec = ExpressiveMotion.slowEffects(),
        label = "waveMoodAccent",
    )
    val infiniteTransition = rememberInfiniteTransition(label = "waveMotion")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "wavePulse",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLargeIncreased))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val radius = size.width * (0.62f + 0.12f * pulse)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(moodAccent.copy(alpha = 0.18f + 0.06f * pulse), Color.Transparent),
                    center = Offset(size.width * 0.86f, size.height * 0.28f),
                    radius = radius,
                ),
                radius = radius,
                center = Offset(size.width * 0.86f, size.height * 0.28f),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 22.dp, bottom = 18.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (mood == WaveMood.DEFAULT) "Моя волна" else "Волна · ${mood.label}",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = mood.subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                // Isolated M3 Expressive 7-sided scalloped cookie Hero FAB (anti-cookie-spam compliant)
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(HeroCookieShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(enabled = !loading, onClick = onPlayWave),
                    contentAlignment = Alignment.Center,
                ) {
                    if (loading) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Запустить Мою волну",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(WaveMood.entries) { item ->
                    Chip(
                        label = item.label,
                        selected = item == mood,
                        onClick = { onSelectMood(item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ForYouRow(
    hasDailyMix: Boolean,
    hasFavorites: Boolean,
    onDailyMix: () -> Unit,
    onFavoritesShuffle: () -> Unit,
    onDiscovery: () -> Unit,
    onNightWave: () -> Unit,
) {
    data class MixTile(
        val title: String,
        val subtitle: String,
        val icon: ImageVector,
        val containerColor: Color,
        val contentColor: Color,
        val onClick: () -> Unit,
    )

    val scheme = MaterialTheme.colorScheme
    val mixes = listOf(
        MixTile(
            "Микс дня",
            if (hasDailyMix) "Собрано для вас" else "Свежая подборка",
            Icons.Default.AutoAwesome,
            scheme.primaryContainer,
            scheme.onPrimaryContainer,
            onDailyMix,
        ),
        MixTile(
            "Любимое",
            if (hasFavorites) "Вперемешку" else "Ваши лайки",
            Icons.Default.Favorite,
            scheme.secondaryContainer,
            scheme.onSecondaryContainer,
            onFavoritesShuffle,
        ),
        MixTile(
            "Открытия",
            "Новые треки",
            Icons.Default.Shuffle,
            scheme.tertiaryContainer,
            scheme.onTertiaryContainer,
            onDiscovery,
        ),
        MixTile(
            "Ночной эфир",
            "Спокойный ритм",
            Icons.Default.PlayArrow,
            scheme.surfaceContainerHigh,
            scheme.onSurface,
            onNightWave,
        ),
    )

    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(mixes) { mix ->
            Column(
                modifier = Modifier
                    .width(148.dp)
                    .height(104.dp)
                    .clip(RoundedCornerShape(ExpressiveCorners.LargeIncreased))
                    .background(mix.containerColor)
                    .clickable(onClick = mix.onClick)
                    .padding(14.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Icon(
                    imageVector = mix.icon,
                    contentDescription = null,
                    tint = mix.contentColor,
                    modifier = Modifier.size(22.dp),
                )
                Column {
                    Text(
                        text = mix.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = mix.contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = mix.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = mix.contentColor.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickTiles(modifier: Modifier = Modifier, onRoute: (String) -> Unit) {
    val tiles = listOf(
        Triple("Любимые", Icons.Default.Favorite, "library:0"),
        Triple("Загрузки", Icons.Default.Download, "library:4"),
        Triple("Поиск", Icons.Default.Search, "search"),
        Triple("Плейлисты", Icons.Default.QueueMusic, "library:3"),
    )
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (label, icon, route) ->
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(58.dp)
                            .clip(RoundedCornerShape(ExpressiveCorners.Large))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .clickable { onRoute(route) }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(ExpressiveCorners.concentric(ExpressiveCorners.Large, 8.dp)))
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContinueCard(track: Track, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            url = track.artworkUri,
            size = 56.dp,
            cornerRadius = ExpressiveCorners.concentric(ExpressiveCorners.ExtraLarge, 12.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Продолжить слушать",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
            )
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.displayArtist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = "Продолжить",
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun TrackCard(track: Track, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(132.dp)
            .clip(RoundedCornerShape(ExpressiveCorners.LargeIncreased))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(8.dp),
    ) {
        Artwork(
            url = track.artworkUri,
            size = 116.dp,
            cornerRadius = ExpressiveCorners.concentric(ExpressiveCorners.LargeIncreased, 8.dp),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = track.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        Text(
            text = track.displayArtist,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        Spacer(modifier = Modifier.height(2.dp))
    }
}

@Composable
private fun AlbumCard(album: Album, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(142.dp)
            .clip(RoundedCornerShape(ExpressiveCorners.LargeIncreased))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(8.dp),
    ) {
        Artwork(
            url = album.artworkUri,
            size = 126.dp,
            cornerRadius = ExpressiveCorners.concentric(ExpressiveCorners.LargeIncreased, 8.dp),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = album.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        Text(
            text = album.artist,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        Spacer(modifier = Modifier.height(2.dp))
    }
}
