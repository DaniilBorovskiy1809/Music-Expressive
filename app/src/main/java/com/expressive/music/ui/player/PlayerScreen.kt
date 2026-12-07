package com.expressive.music.ui.player

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Textsms
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expressive.music.data.model.Track
import com.expressive.music.ui.components.Artwork
import com.expressive.music.ui.components.ConnectedButtonGroup
import com.expressive.music.ui.components.ConnectedGroupItem
import com.expressive.music.ui.components.EmptyState
import com.expressive.music.ui.components.ExpressivePlayButton
import com.expressive.music.ui.components.TrackRow
import com.expressive.music.ui.components.WavyAudioSlider
import com.expressive.music.ui.theme.ExpressiveCorners
import com.expressive.music.ui.theme.ExpressiveMotion
import com.expressive.music.ui.theme.ScreenBackground
import com.expressive.music.ui.theme.rememberArtworkGradient
import com.expressive.music.util.formatDuration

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
    var seekFraction by remember { mutableStateOf<Float?>(null) }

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
        animationSpec = ExpressiveMotion.slowEffects(),
        label = "playerGlowPrimary",
    )
    val glowSecondary by animateColorAsState(
        targetValue = artworkGradient.secondary,
        animationSpec = ExpressiveMotion.slowEffects(),
        label = "playerGlowSecondary",
    )

    // Smooth organic ambient breathing (no jittery tremor)
    val ambientTransition = rememberInfiniteTransition(label = "ambientGlow")
    val ambientRaw by ambientTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "ambientFactor",
    )
    val ambient = if (state.isPlaying) ambientRaw else 0.25f

    // Smooth M3 Expressive spatial scale on artwork (1.0 playing, 0.94 paused)
    val artworkScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1.0f else 0.94f,
        animationSpec = ExpressiveMotion.defaultSpatial(),
        label = "artworkScale",
    )

    val modeItems = remember {
        listOf(
            ConnectedGroupItem(PlayerTab.ARTWORK.name, "Обложка", Icons.Default.GraphicEq),
            ConnectedGroupItem(PlayerTab.LYRICS.name, "Текст", Icons.Default.Textsms),
            ConnectedGroupItem(PlayerTab.CLIP.name, "Клип", Icons.Default.OndemandVideo),
            ConnectedGroupItem(PlayerTab.QUEUE.name, "Очередь", Icons.Default.QueueMusic),
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        glowPrimary.copy(alpha = 0.72f),
                        glowSecondary.copy(alpha = 0.48f),
                        ScreenBackground,
                    ),
                ),
            ),
    ) {
        // Calm, organic radial glow derived from artwork palette
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r1 = size.width * (0.85f + 0.10f * ambient)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        glowPrimary.copy(alpha = 0.46f + 0.14f * ambient),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.30f),
                    radius = r1,
                ),
                radius = r1,
                center = Offset(size.width * 0.5f, size.height * 0.30f),
            )
            val r2 = size.width * (0.72f + 0.10f * (1f - ambient))
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        glowSecondary.copy(alpha = 0.36f + 0.12f * (1f - ambient)),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.22f, size.height * 0.66f),
                    radius = r2,
                ),
                radius = r2,
                center = Offset(size.width * 0.22f, size.height * 0.66f),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Top bar with tonal pill controls (48dp touch targets)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.24f))
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "Свернуть",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = if (track == null) "Ничего не играет" else "Сейчас играет",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.72f),
                    )
                    if (!track?.sourceName.isNullOrBlank()) {
                        Text(
                            text = track?.sourceName.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                val isDownloaded = track != null && downloadedIds.contains(track.id)
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(
                            if (isDownloaded) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                            else Color.Black.copy(alpha = 0.24f),
                        )
                        .clickable(enabled = track != null && !isDownloaded) { viewModel.download() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isDownloaded) Icons.Default.DownloadDone else Icons.Default.Download,
                        contentDescription = if (isDownloaded) "Скачано" else "Скачать",
                        tint = if (isDownloaded) MaterialTheme.colorScheme.onPrimaryContainer else Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            if (track == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        icon = Icons.Default.WifiOff,
                        title = "Ничего не играет",
                        subtitle = "Выберите трек на главной, в поиске или медиатеке",
                    )
                }
                return@Column
            }

            // Main content area: Artwork / Lyrics / Clip / Queue
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            ) {
                when (tab) {
                    PlayerTab.ARTWORK -> {
                        Artwork(
                            url = track.artworkUri,
                            size = 292.dp,
                            cornerRadius = ExpressiveCorners.ExtraLarge,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .graphicsLayer {
                                    scaleX = artworkScale
                                    scaleY = artworkScale
                                },
                        )
                    }

                    PlayerTab.LYRICS -> LyricsPanel(
                        primaryColor = glowPrimary,
                        secondaryColor = glowSecondary,
                        ambient = ambient,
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
                        isPlaying = state.isPlaying,
                        onSelect = { index -> viewModel.controller.playFromQueue(index) },
                    )
                }
            }

            // Bottom M3 Expressive Control Dock (32dp ExtraLargeIncreased)
            if (!fullScreenLyrics || tab != PlayerTab.LYRICS) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .clip(RoundedCornerShape(ExpressiveCorners.ExtraLargeIncreased))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f))
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                ) {
                    // Track title + artist + Favorite pill button
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = track.displayArtist,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        val isFav = favoriteIds.contains(track.id)
                        val favBg by animateColorAsState(
                            targetValue = if (isFav) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            animationSpec = ExpressiveMotion.fastEffects(),
                            label = "playerFavBg",
                        )
                        val favFg by animateColorAsState(
                            targetValue = if (isFav) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            animationSpec = ExpressiveMotion.fastEffects(),
                            label = "playerFavFg",
                        )
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(favBg)
                                .clickable { viewModel.toggleFavorite() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isFav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = "Избранное",
                                tint = favFg,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // M3 Expressive Wavy Audio Scrubber
                    val duration = state.durationMs.coerceAtLeast(1L)
                    val currentFraction = seekFraction ?: (state.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                    val displayedPosMs = (currentFraction * duration).toLong()

                    WavyAudioSlider(
                        value = currentFraction,
                        onValueChange = { seekFraction = it },
                        onValueChangeFinished = {
                            seekFraction?.let { viewModel.controller.seekTo((it * duration).toLong()) }
                            seekFraction = null
                        },
                        isPlaying = state.isPlaying,
                        activeColor = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatDuration(displayedPosMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = if (track.isLive) "ЭФИР" else formatDuration(state.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Transport Controls with Morphing Play/Pause Button
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ControlIconButton(
                            icon = Icons.Default.Shuffle,
                            active = state.shuffle,
                            contentDescription = "Перемешать",
                            onClick = { viewModel.controller.setShuffle(!state.shuffle) },
                        )
                        ControlIconButton(
                            icon = Icons.Default.SkipPrevious,
                            active = false,
                            contentDescription = "Предыдущий",
                            onClick = { viewModel.controller.previous() },
                            iconSize = 30.dp,
                        )
                        ExpressivePlayButton(
                            isPlaying = state.isPlaying,
                            onClick = { viewModel.controller.togglePlayPause() },
                            size = 68.dp,
                            iconSize = 34.dp,
                        )
                        ControlIconButton(
                            icon = Icons.Default.SkipNext,
                            active = false,
                            contentDescription = "Следующий",
                            onClick = { viewModel.controller.next() },
                            iconSize = 30.dp,
                        )
                        ControlIconButton(
                            icon = if (state.repeatMode == androidx.media3.common.Player.REPEAT_MODE_ONE) {
                                Icons.Default.RepeatOne
                            } else {
                                Icons.Default.Repeat
                            },
                            active = state.repeatMode != androidx.media3.common.Player.REPEAT_MODE_OFF,
                            contentDescription = "Повтор",
                            onClick = { viewModel.controller.cycleRepeat() },
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Connected Button Group for Player Modes
                    ConnectedButtonGroup(
                        items = modeItems,
                        selectedId = tab.name,
                        onSelect = { id ->
                            val target = PlayerTab.entries.firstOrNull { it.name == id } ?: return@ConnectedButtonGroup
                            if (target == PlayerTab.CLIP) fullScreenLyrics = false
                            tab = target
                        },
                        showCheckmark = false,
                        activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    // Utility Pills: Sleep Timer & Playback Speed
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        UtilityPill(
                            icon = Icons.Default.Bedtime,
                            label = state.sleepTimerRemainingMs?.let { "Сон · ${formatDuration(it)}" } ?: "Таймер сна",
                            active = state.sleepTimerRemainingMs != null,
                            onClick = { viewModel.controller.cycleSleepTimer() },
                            modifier = Modifier.weight(1f),
                        )
                        UtilityPill(
                            icon = Icons.Default.Speed,
                            label = "Скорость · ${state.playbackSpeed}x",
                            active = state.playbackSpeed != 1f,
                            onClick = { viewModel.controller.cyclePlaybackSpeed() },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlIconButton(
    icon: ImageVector,
    active: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconSize: Dp = 24.dp,
) {
    val bg by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            Color.Transparent
        },
        animationSpec = ExpressiveMotion.fastEffects(),
        label = "ctrlBg",
    )
    val fg by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = ExpressiveMotion.fastEffects(),
        label = "ctrlFg",
    )
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = fg,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
private fun UtilityPill(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = ExpressiveMotion.fastEffects(),
        label = "utilPillBg",
    )
    val fg by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = ExpressiveMotion.fastEffects(),
        label = "utilPillFg",
    )
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LyricsPanel(
    primaryColor: Color,
    secondaryColor: Color,
    ambient: Float,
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
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(
                        primaryColor.copy(alpha = 0.80f),
                        secondaryColor.copy(alpha = 0.64f),
                        Color(0xFF0C0E13),
                    ),
                ),
            )
            val r = size.width * (0.72f + 0.14f * ambient)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primaryColor.copy(alpha = 0.30f + 0.16f * ambient), Color.Transparent),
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
                    Text("Ищем синхронизированный текст…", color = Color.White.copy(alpha = 0.82f))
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
                        text = "Проверяем встроенные теги, lrclib и lyrics.ovh",
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable(onClick = onRetry)
                            .padding(horizontal = 22.dp, vertical = 12.dp),
                    ) {
                        Text(
                            text = "Искать заново",
                            color = Color.Black,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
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
                    contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 24.dp, bottom = 72.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (lyrics.isSynced) {
                        itemsIndexed(lyrics.synced) { index, line ->
                            val isActive = index == currentIndex
                            val isPast = currentIndex >= 0 && index < currentIndex
                            val targetColor = when {
                                isActive -> Color.White
                                isPast -> Color.White.copy(alpha = 0.36f)
                                else -> Color.White.copy(alpha = 0.66f)
                            }
                            val lineColor by animateColorAsState(
                                targetValue = targetColor,
                                animationSpec = ExpressiveMotion.fastEffects(),
                                label = "lyricLineColor",
                            )
                            Text(
                                text = line.text,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = if (isActive) FontWeight.Black else FontWeight.Bold,
                                color = lineColor,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(ExpressiveCorners.Medium))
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
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.92f))
                                    .clickable(onClick = onSave)
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = if (lyrics.isSynced) "Сохранить .lrc" else "Сохранить текст",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.Black,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.18f))
                                    .clickable(onClick = onRetry)
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = "Обновить",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White,
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = lyrics.source,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.58f),
                            )
                        }
                    }
                }
            }
        }

        // Fullscreen toggle button
        IconButton(
            onClick = onToggleFullScreen,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.30f)),
        ) {
            Icon(
                imageVector = if (fullScreen) Icons.Default.CloseFullscreen else Icons.Default.OpenInFull,
                contentDescription = if (fullScreen) "Свернуть текст" else "На весь экран",
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
        }

        // Morphing floating Play/Pause button in fullscreen lyrics mode
        if (fullScreen) {
            ExpressivePlayButton(
                isPlaying = isPlaying,
                onClick = onTogglePlayPause,
                size = 58.dp,
                iconSize = 30.dp,
                containerColor = Color.White,
                contentColor = Color.Black,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(18.dp),
            )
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
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
        contentAlignment = Alignment.Center,
    ) {
        when {
            clipState.loading -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Ищем официальный клип на YouTube…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = clipState.error ?: "Клип не найден",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .clickable(onClick = onRetry)
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = "Искать снова",
                            color = MaterialTheme.colorScheme.onPrimary,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QueuePanel(
    queue: List<Track>,
    currentIndex: Int,
    isPlaying: Boolean,
    onSelect: (Int) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
            .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.78f)),
    ) {
        if (queue.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Очередь пуста",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return
        }
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(queue, key = { index, track -> "$index-${track.id}" }) { index, track ->
                TrackRow(
                    track = track,
                    onClick = { onSelect(index) },
                    isCurrent = index == currentIndex,
                    isPlaying = isPlaying && index == currentIndex,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
        }
    }
}
