package com.expressive.music.ui.player

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.OpenInFull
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expressive.music.data.model.Track
import com.expressive.music.ui.components.Artwork
import com.expressive.music.ui.components.EmptyState
import com.expressive.music.ui.components.TrackRow
import com.expressive.music.ui.theme.Accent
import com.expressive.music.ui.theme.ScreenBackground
import com.expressive.music.ui.theme.TextSecondary
import com.expressive.music.ui.theme.rememberArtworkGradient
import com.expressive.music.util.formatDuration
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

private enum class PlayerTab { ARTWORK, LYRICS, CLIP, QUEUE }

@Composable
fun PlayerScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlayerViewModel = viewModel(),
) {
    val state by viewModel.playerState.collectAsStateWithLifecycle()
    val lyricsState by viewModel.lyricsState.collectAsStateWithLifecycle()
    val clipState by viewModel.clipState.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    val downloadedIds by viewModel.downloadedIds.collectAsStateWithLifecycle()
    val track = state.current

    var tab by remember { mutableStateOf(PlayerTab.ARTWORK) }
    var fullScreenLyrics by remember { mutableStateOf(false) }
    var seekPosition by remember { mutableStateOf<Float?>(null) }

    LaunchedEffect(state.current?.id) {
        tab = PlayerTab.ARTWORK
        fullScreenLyrics = false
    }
    LaunchedEffect(tab, state.current?.id) {
        if (tab == PlayerTab.CLIP && state.current != null) {
            viewModel.loadClip()
            if (state.isPlaying) viewModel.controller.togglePlayPause()
        }
    }

    val artworkGradient = rememberArtworkGradient(track?.artworkUri)
    val glowPrimary by animateColorAsState(
        targetValue = artworkGradient.primary,
        animationSpec = tween(900),
        label = "playerGlowPrimary",
    )
    val glowSecondary by animateColorAsState(
        targetValue = artworkGradient.secondary,
        animationSpec = tween(900),
        label = "playerGlowSecondary",
    )
    val pulseTransition = rememberInfiniteTransition(label = "artworkPulse")
    val pulseRaw by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseFactor",
    )
    // Ритмический бит (~125 BPM): резкий удар + экспоненциальное затухание и дрожание фона
    val beatPhase by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 480, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "beatPhase",
    )
    val pulse = if (state.isPlaying) pulseRaw else 0.15f
    val beat = if (state.isPlaying) (1f - beatPhase).pow(3.2f) else 0f
    val tremorX = if (state.isPlaying) (sin(beatPhase * 6.0 * PI) * 14.0 * beat).toFloat() else 0f
    val tremorY = if (state.isPlaying) (cos(beatPhase * 4.0 * PI) * 10.0 * beat).toFloat() else 0f

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        glowPrimary.copy(alpha = 0.72f),
                        glowSecondary.copy(alpha = 0.52f),
                        ScreenBackground,
                    ),
                ),
            ),
    ) {
        // Динамический фон цвета обложки, который пульсирует и дрожит в такт биту
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r1 = size.width * (0.82f + 0.14f * pulse + 0.12f * beat)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        glowPrimary.copy(alpha = (0.55f + 0.15f * pulse + 0.22f * beat).coerceAtMost(0.95f)),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.5f + tremorX, size.height * 0.34f + tremorY),
                    radius = r1,
                ),
                radius = r1,
                center = Offset(size.width * 0.5f + tremorX, size.height * 0.34f + tremorY),
            )
            val r2 = size.width * (0.72f + 0.12f * (1f - pulse) + 0.10f * beat)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        glowSecondary.copy(alpha = (0.45f + 0.14f * (1f - pulse) + 0.18f * beat).coerceAtMost(0.90f)),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.25f - tremorX * 0.8f, size.height * 0.68f - tremorY),
                    radius = r2,
                ),
                radius = r2,
                center = Offset(size.width * 0.25f - tremorX * 0.8f, size.height * 0.68f - tremorY),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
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
                        size = 276.dp,
                        cornerRadius = 28.dp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 18.dp)
                            .graphicsLayer {
                                val s = 1f + 0.032f * beat
                                scaleX = s
                                scaleY = s
                                translationX = tremorX * 0.18f
                                translationY = tremorY * 0.18f
                            },
                    )
                }

                PlayerTab.LYRICS -> LyricsPanel(
                    primaryColor = glowPrimary,
                    secondaryColor = glowSecondary,
                    pulse = pulse,
                    lyricsState = lyricsState,
                    positionMs = state.positionMs,
                    fullScreen = fullScreenLyrics,
                    isPlaying = state.isPlaying,
                    onToggleFullScreen = { fullScreenLyrics = !fullScreenLyrics },
                    onTogglePlayPause = { viewModel.controller.togglePlayPause() },
                    onSeek = { viewModel.controller.seekTo(it) },
                    onRetry = { viewModel.loadLyrics(force = true) },
                    onSave = { viewModel.saveLyricsLocally() },
                )

                PlayerTab.CLIP -> YouTubeClipPanel(
                    clipState = clipState,
                    onRetry = { viewModel.loadClip(force = true) },
                )

                PlayerTab.QUEUE -> QueuePanel(
                    queue = state.queue,
                    currentIndex = state.queueIndex,
                    onSelect = { index -> viewModel.controller.playFromQueue(index) },
                )
            }
        }

        // нижняя панель управления — прижата к низу экрана для удобного управления одной рукой
        if (!fullScreenLyrics || tab != PlayerTab.LYRICS) Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Color.Black.copy(alpha = 0.34f))
                .padding(horizontal = 16.dp, vertical = 14.dp),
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
                    icon = Icons.Default.OndemandVideo,
                    label = "Клип",
                    selected = tab == PlayerTab.CLIP,
                    onClick = {
                        fullScreenLyrics = false
                        tab = PlayerTab.CLIP
                    },
                )
                PlayerTabButton(
                    icon = Icons.Default.QueueMusic,
                    label = "Очередь",
                    selected = tab == PlayerTab.QUEUE,
                    onClick = { tab = PlayerTab.QUEUE },
                )
                PlayerTabButton(
                    icon = Icons.Default.Bedtime,
                    label = state.sleepTimerRemainingMs?.let { formatDuration(it) } ?: "Сон",
                    selected = state.sleepTimerRemainingMs != null,
                    onClick = { viewModel.controller.cycleSleepTimer() },
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { viewModel.controller.cyclePlaybackSpeed() }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "${state.playbackSpeed}x",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (state.playbackSpeed != 1f) Accent else TextSecondary,
                    )
                    Text(
                        text = "Скорость",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (state.playbackSpeed != 1f) Accent else TextSecondary,
                    )
                }
            }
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
    primaryColor: Color,
    secondaryColor: Color,
    pulse: Float,
    lyricsState: LyricsUiState,
    positionMs: Long,
    fullScreen: Boolean,
    isPlaying: Boolean,
    onToggleFullScreen: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onRetry: () -> Unit,
    onSave: () -> Unit,
) {
    val lyrics = lyricsState.lyrics
    val listState = rememberLazyListState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xFF0E1015)),
    ) {
        // Пульсирующий градиент обложки на фоне текста в стиле Spotify
        Canvas(modifier = Modifier.matchParentSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(
                        primaryColor.copy(alpha = 0.85f),
                        secondaryColor.copy(alpha = 0.72f),
                        Color(0xFF0C0D12),
                    ),
                ),
            )
            val r = size.width * (0.70f + 0.18f * pulse)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primaryColor.copy(alpha = 0.35f + 0.20f * pulse), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.35f),
                    radius = r,
                ),
                radius = r,
                center = Offset(size.width * 0.5f, size.height * 0.35f),
            )
        }
        when {
            lyricsState.loading -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(color = Color.White)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Ищем синхронизированный текст…", color = Color.White.copy(alpha = 0.8f))
                }
            }

            lyrics == null || lyrics.text.isBlank() -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "Текст не найден",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Попробуйте повторить поиск — проверяем встроенные теги, lrclib и lyrics.ovh",
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Text(
                        text = "Искать заново",
                        color = Color.Black,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.White)
                            .clickable(onClick = onRetry)
                            .padding(horizontal = 20.dp, vertical = 10.dp),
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
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 22.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (lyrics.isSynced) {
                        itemsIndexed(lyrics.synced) { index, line ->
                            val isActive = index == currentIndex
                            val isPast = currentIndex >= 0 && index < currentIndex
                            val targetColor = when {
                                isActive -> Color.White
                                isPast -> Color.White.copy(alpha = 0.36f)
                                else -> Color.White.copy(alpha = 0.68f)
                            }
                            val lineColor by animateColorAsState(
                                targetValue = targetColor,
                                animationSpec = tween(220),
                                label = "lyricLineColor",
                            )
                            Text(
                                text = line.text,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Bold,
                                color = lineColor,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSeek(line.timeMs) }
                                    .padding(vertical = 2.dp),
                            )
                        }
                    } else {
                        item {
                            Text(
                                text = lyrics.plain.orEmpty(),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White.copy(alpha = 0.92f),
                            )
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (lyrics.isSynced) "Сохранить .lrc" else "Сохранить текст",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.Black,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White.copy(alpha = 0.9f))
                                    .clickable(onClick = onSave)
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                            Text(
                                text = "Обновить",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.White.copy(alpha = 0.16f))
                                    .clickable(onClick = onRetry)
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = lyrics.source,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.55f),
                            )
                        }
                    }
                }
            }
        }

        // Кнопка полноэкранного режима текста на весь экран телефона
        IconButton(
            onClick = onToggleFullScreen,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.28f)),
        ) {
            Icon(
                imageVector = if (fullScreen) Icons.Default.CloseFullscreen else Icons.Default.OpenInFull,
                contentDescription = if (fullScreen) "Свернуть текст" else "На весь экран",
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
        }

        // Плавающая кнопка Play/Pause в полноэкранном режиме текста
        if (fullScreen) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(18.dp)
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .clickable(onClick = onTogglePlayPause),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Пауза" else "Играть",
                    tint = Color.Black,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubeClipPanel(
    clipState: ClipUiState,
    onRetry: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 6.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xFF0E1016)),
        contentAlignment = Alignment.Center,
    ) {
        when {
            clipState.loading -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Accent)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Ищем официальный клип на YouTube…", color = TextSecondary)
                }
            }

            clipState.videoId != null -> {
                val videoId = clipState.videoId
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            webChromeClient = WebChromeClient()
                            webViewClient = WebViewClient()
                            setBackgroundColor(android.graphics.Color.BLACK)
                            loadUrl("https://www.youtube-nocookie.com/embed/$videoId?autoplay=1&rel=0&playsinline=1")
                        }
                    },
                    update = { webView ->
                        val target = "https://www.youtube-nocookie.com/embed/$videoId?autoplay=1&rel=0&playsinline=1"
                        if (webView.url != target) {
                            webView.loadUrl(target)
                        }
                    },
                )
            }

            else -> {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Default.OndemandVideo,
                        contentDescription = null,
                        tint = Accent,
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = clipState.error ?: "Клип не найден",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Искать снова",
                        color = Color.Black,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Accent)
                            .clickable(onClick = onRetry)
                            .padding(horizontal = 18.dp, vertical = 10.dp),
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
