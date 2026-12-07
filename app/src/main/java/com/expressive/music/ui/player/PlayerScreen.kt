package com.expressive.music.ui.player

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Textsms
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expressive.music.data.model.Track
import com.expressive.music.ui.components.Artwork
import com.expressive.music.ui.components.EmptyState
import com.expressive.music.ui.components.TrackRow
import com.expressive.music.ui.theme.Accent
import com.expressive.music.ui.theme.ScreenBackground
import com.expressive.music.ui.theme.TextSecondary
import com.expressive.music.util.formatDuration

private enum class PlayerTab { ARTWORK, LYRICS, QUEUE }

@Composable
fun PlayerScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlayerViewModel = viewModel(),
) {
    val state by viewModel.playerState.collectAsStateWithLifecycle()
    val lyricsState by viewModel.lyricsState.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    val downloadedIds by viewModel.downloadedIds.collectAsStateWithLifecycle()
    val track = state.current

    var tab by remember { mutableStateOf(PlayerTab.ARTWORK) }
    var seekPosition by remember { mutableStateOf<Float?>(null) }

    LaunchedEffect(state.current?.id) { tab = PlayerTab.ARTWORK }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF173A31), Color(0xFF101613), ScreenBackground),
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // шапка
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowDropDown, contentDescription = "Свернуть", modifier = Modifier.size(32.dp))
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = if (track == null) "Ничего не играет" else "Сейчас играет",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary,
                )
                Text(
                    text = track?.sourceName ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (track != null && downloadedIds.contains(track.id)) {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = "Скачано",
                    tint = Accent,
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .size(22.dp),
                )
            } else {
                IconButton(onClick = { viewModel.download() }, enabled = track != null) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = "Скачать",
                        tint = TextSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }

        if (track == null) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                EmptyState(
                    icon = Icons.Default.WifiOff,
                    title = "Ничего не играет",
                    subtitle = "Выберите трек на главной, в поиске или медиатеке",
                )
            }
            return@Column
        }

        // основная область: обложка / текст / очередь
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 8.dp),
        ) {
            when (tab) {
                PlayerTab.ARTWORK -> {
                    Artwork(
                        url = track.artworkUri,
                        size = 260.dp,
                        cornerRadius = 18.dp,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                PlayerTab.LYRICS -> LyricsPanel(
                    lyricsState = lyricsState,
                    positionMs = state.positionMs,
                    onRetry = { viewModel.loadLyrics(force = true) },
                    onSave = { viewModel.saveLyricsLocally() },
                )

                PlayerTab.QUEUE -> QueuePanel(
                    queue = state.queue,
                    currentIndex = state.queueIndex,
                    onSelect = { index -> viewModel.controller.playFromQueue(index) },
                )
            }
        }

        // нижняя панель управления
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = track.displayArtist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { viewModel.toggleFavorite() }) {
                    Icon(
                        imageVector = if (favoriteIds.contains(track.id)) Icons.Default.Favorite
                        else Icons.Default.FavoriteBorder,
                        contentDescription = "Избранное",
                        tint = if (favoriteIds.contains(track.id)) Accent else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            val duration = state.durationMs.coerceAtLeast(1L)
            val position = seekPosition ?: state.positionMs
            Slider(
                value = position.toFloat().coerceIn(0f, duration.toFloat()),
                onValueChange = { seekPosition = it },
                onValueChangeFinished = {
                    seekPosition?.let { viewModel.controller.seekTo(it.toLong()) }
                    seekPosition = null
                },
                valueRange = 0f..duration.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = Color.White.copy(alpha = 0.2f),
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatDuration(position.toLong()),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                Text(
                    text = if (track.isLive) "эфир" else formatDuration(state.durationMs),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ControlIcon(
                    icon = Icons.Default.Shuffle,
                    active = state.shuffle,
                    contentDescription = "Перемешать",
                    onClick = { viewModel.controller.setShuffle(!state.shuffle) },
                )
                ControlIcon(
                    icon = Icons.Default.SkipPrevious,
                    active = false,
                    contentDescription = "Предыдущий",
                    onClick = { viewModel.controller.previous() },
                    size = 34.dp,
                )
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable { viewModel.controller.togglePlayPause() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (state.isPlaying) "Пауза" else "Играть",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(36.dp),
                    )
                }
                ControlIcon(
                    icon = Icons.Default.SkipNext,
                    active = false,
                    contentDescription = "Следующий",
                    onClick = { viewModel.controller.next() },
                    size = 34.dp,
                )
                ControlIcon(
                    icon = if (state.repeatMode == androidx.media3.common.Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne
                    else Icons.Default.Repeat,
                    active = state.repeatMode != androidx.media3.common.Player.REPEAT_MODE_OFF,
                    contentDescription = "Повтор",
                    onClick = { viewModel.controller.cycleRepeat() },
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                PlayerTabButton(
                    icon = Icons.Default.GraphicEq,
                    label = "Обложка",
                    selected = tab == PlayerTab.ARTWORK,
                    onClick = { tab = PlayerTab.ARTWORK },
                )
                PlayerTabButton(
                    icon = Icons.Default.Textsms,
                    label = "Текст",
                    selected = tab == PlayerTab.LYRICS,
                    onClick = { tab = PlayerTab.LYRICS },
                )
                PlayerTabButton(
                    icon = Icons.Default.QueueMusic,
                    label = "Очередь",
                    selected = tab == PlayerTab.QUEUE,
                    onClick = { tab = PlayerTab.QUEUE },
                )
            }
        }
    }
}

@Composable
private fun ControlIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 26.dp,
) {
    Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        tint = if (active) Accent else MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(4.dp),
    )
}

@Composable
private fun PlayerTabButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) Accent else TextSecondary,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) Accent else TextSecondary,
        )
    }
}

@Composable
private fun LyricsPanel(
    lyricsState: LyricsUiState,
    positionMs: Long,
    onRetry: () -> Unit,
    onSave: () -> Unit,
) {
    val lyrics = lyricsState.lyrics
    val listState = rememberLazyListState()

    when {
        lyricsState.loading -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(color = Accent)
                Spacer(modifier = Modifier.height(12.dp))
                Text("Ищем текст…", color = TextSecondary)
            }
        }

        lyrics == null || lyrics.text.isBlank() -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("Текст не найден", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Он появится здесь, как только будет найден",
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Поиск заново",
                    color = Accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onRetry)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }

        else -> {
            val currentIndex = lyrics.indexAt(positionMs)
            LaunchedEffect(currentIndex) {
                if (currentIndex >= 0 && lyrics.synced.isNotEmpty()) {
                    listState.animateScrollToItem((currentIndex - 2).coerceAtLeast(0))
                }
            }
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (lyrics.isSynced) {
                    itemsIndexed(lyrics.synced) { index, line ->
                        val active = index == currentIndex
                        Text(
                            text = line.text,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            color = if (active) Accent else TextSecondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (active) Color.White.copy(alpha = 0.06f) else Color.Transparent
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                } else {
                    item {
                        Text(
                            text = lyrics.plain.orEmpty(),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                }
                item {
                    Text(
                        text = if (lyrics.isSynced) "Сохранить текст локально" else "Без таймкодов · сохранить локально",
                        style = MaterialTheme.typography.bodySmall,
                        color = Accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onSave)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun QueuePanel(
    queue: List<Track>,
    currentIndex: Int,
    onSelect: (Int) -> Unit,
) {
    if (queue.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("Очередь пуста", color = TextSecondary)
        }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(queue, key = { index, track -> "$index-${track.id}" }) { index, track ->
            TrackRow(
                track = track,
                onClick = { onSelect(index) },
                isCurrent = index == currentIndex,
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }
    }
}
