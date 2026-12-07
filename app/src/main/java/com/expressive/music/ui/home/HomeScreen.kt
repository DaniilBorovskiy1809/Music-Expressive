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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import com.expressive.music.ui.components.EmptyState
import com.expressive.music.ui.components.SectionHeader
import com.expressive.music.ui.theme.TextSecondary
import kotlin.math.cos
import kotlin.math.sin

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
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 16.dp, top = 20.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.offlineMode) "Офлайн-режим · без интернета" else "Для вас",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state.offlineMode) MaterialTheme.colorScheme.primary else TextSecondary,
                    )
                    Text(
                        text = "Expressive",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (state.offlineMode) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant,
                        )
                        .clickable { viewModel.toggleOfflineMode() }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.WifiOff,
                        contentDescription = "Офлайн-режим",
                        tint = if (state.offlineMode) MaterialTheme.colorScheme.onPrimary else TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (state.offlineMode) "Офлайн" else "Сеть",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (state.offlineMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        // Главный блок в стиле Яндекс Музыки — «Моя волна»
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

        // Коллекция «Для вас» (Микс дня, Любимое вперемешку, Открытия)
        item {
            Spacer(modifier = Modifier.height(6.dp))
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

        item {
            Spacer(modifier = Modifier.height(12.dp))
            QuickTiles(
                modifier = Modifier.padding(horizontal = 16.dp),
                onRoute = onRoute,
            )
        }

        state.lastPlayed?.let { last ->
            item {
                ContinueCard(
                    track = last,
                    onClick = { viewModel.play(listOf(last)) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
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
            item { SectionHeader(title = "Вы недавно слушали", actionLabel = "Все", onAction = { onRoute("library") }) }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(state.recent, key = { "recent:${it.id}" }) { track ->
                        TrackCard(track = track, onClick = { viewModel.play(state.recent, state.recent.indexOf(track)) })
                    }
                }
            }
        }

        if (state.favorites.isNotEmpty()) {
            item { SectionHeader(title = "Любимые треки", actionLabel = "Все", onAction = { onRoute("library:0") }) }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(state.favorites, key = { "fav:${it.id}" }) { track ->
                        TrackCard(track = track, onClick = { viewModel.play(state.favorites, state.favorites.indexOf(track)) })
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
private fun MyWaveHeroCard(
    mood: WaveMood,
    loading: Boolean,
    onPlayWave: () -> Unit,
    onSelectMood: (WaveMood) -> Unit,
    modifier: Modifier = Modifier,
) {
    val primaryColor by animateColorAsState(
        targetValue = Color(mood.accentHex),
        animationSpec = tween(600),
        label = "wavePrimary",
    )
    val secondaryColor by animateColorAsState(
        targetValue = Color(mood.secondaryHex),
        animationSpec = tween(600),
        label = "waveSecondary",
    )

    val infiniteTransition = rememberInfiniteTransition(label = "waveMotion")
    val phase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wavePhase",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xFF121318))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(24.dp)),
    ) {
        // Живой градиентный фон «Моей волны»
        Canvas(modifier = Modifier.matchParentSize()) {
            val cx1 = size.width * (0.28f + 0.14f * cos(phase))
            val cy1 = size.height * (0.32f + 0.12f * sin(phase))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primaryColor.copy(alpha = 0.42f), Color.Transparent),
                    center = Offset(cx1, cy1),
                    radius = size.width * 0.65f,
                ),
                radius = size.width * 0.65f,
                center = Offset(cx1, cy1),
            )

            val cx2 = size.width * (0.76f + 0.12f * sin(phase))
            val cy2 = size.height * (0.58f + 0.14f * cos(phase))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(secondaryColor.copy(alpha = 0.36f), Color.Transparent),
                    center = Offset(cx2, cy2),
                    radius = size.width * 0.60f,
                ),
                radius = size.width * 0.60f,
                center = Offset(cx2, cy2),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 22.dp, bottom = 16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = primaryColor,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "БЕСКОНЕЧНЫЙ ПОТОК",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.72f),
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (mood == WaveMood.DEFAULT) "Моя волна" else "Волна · ${mood.label}",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = mood.subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.78f),
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(listOf(primaryColor, secondaryColor)),
                        )
                        .clickable(enabled = !loading, onClick = onPlayWave),
                    contentAlignment = Alignment.Center,
                ) {
                    if (loading) {
                        CircularProgressIndicator(
                            color = Color.Black,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(24.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Запустить Мою волну",
                            tint = Color.Black,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Настройка волны по настроению
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(WaveMood.entries) { item ->
                    val selected = item == mood
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (selected) Color.White else Color.White.copy(alpha = 0.10f),
                            )
                            .clickable { onSelectMood(item) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) Color.Black else Color.White.copy(alpha = 0.9f),
                        )
                    }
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
        val start: Color,
        val end: Color,
        val icon: ImageVector,
        val onClick: () -> Unit,
    )

    val mixes = listOf(
        MixTile(
            title = "Микс дня",
            subtitle = if (hasDailyMix) "Собрано для вас" else "Свежая подборка",
            start = Color(0xFF2B1B54),
            end = Color(0xFF7B2CBF),
            icon = Icons.Default.AutoAwesome,
            onClick = onDailyMix,
        ),
        MixTile(
            title = "Любимое",
            subtitle = if (hasFavorites) "Вперемешку" else "Ваши лайки",
            start = Color(0xFF4A1525),
            end = Color(0xFFD90429),
            icon = Icons.Default.Favorite,
            onClick = onFavoritesShuffle,
        ),
        MixTile(
            title = "Открытия",
            subtitle = "Новые треки",
            start = Color(0xFF0E3B2E),
            end = Color(0xFF14B86A),
            icon = Icons.Default.Shuffle,
            onClick = onDiscovery,
        ),
        MixTile(
            title = "Ночной эфир",
            subtitle = "Неон и драйв",
            start = Color(0xFF102542),
            end = Color(0xFF3A86FF),
            icon = Icons.Default.PlayArrow,
            onClick = onNightWave,
        ),
    )

    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(mixes) { mix ->
            Column(
                modifier = Modifier
                    .width(148.dp)
                    .height(104.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Brush.linearGradient(listOf(mix.start, mix.end)))
                    .clickable(onClick = mix.onClick)
                    .padding(14.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Icon(
                    imageVector = mix.icon,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(22.dp),
                )
                Column {
                    Text(
                        text = mix.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = mix.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.8f),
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
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { onRoute(route) }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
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
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(url = track.artworkUri, size = 56.dp, cornerRadius = 10.dp)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Продолжить слушать",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.75f),
            )
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.displayArtist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.Default.PlayArrow,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(28.dp),
        )
    }
}

@Composable
private fun TrackCard(track: Track, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(124.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(10.dp),
    ) {
        Artwork(url = track.artworkUri, size = 104.dp, cornerRadius = 8.dp)
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = track.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = track.displayArtist,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AlbumCard(album: Album, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(136.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(8.dp),
    ) {
        Artwork(url = album.artworkUri, size = 120.dp, cornerRadius = 8.dp)
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = album.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = album.artist,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
