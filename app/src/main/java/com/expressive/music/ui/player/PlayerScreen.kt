package com.expressive.music.ui.player

import android.content.Intent
import android.net.Uri
import android.view.TextureView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Textsms
import androidx.compose.material.icons.filled.ThumbDownOffAlt
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expressive.music.data.db.DownloadEntity
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil.compose.AsyncImage
import com.expressive.music.data.model.Track
import com.expressive.music.playback.PlayerController
import com.expressive.music.data.net.Http
import com.expressive.music.ui.components.Chip
import com.expressive.music.ui.components.ConfirmDialog
import com.expressive.music.ui.components.EmptyState
import com.expressive.music.ui.components.ExpressivePlayButton
import com.expressive.music.ui.components.PlaylistPickerDialog
import com.expressive.music.ui.components.TrackInfoContent
import com.expressive.music.ui.components.TrackRow
import com.expressive.music.ui.components.WavyAudioSlider
import com.expressive.music.ui.components.WavyProgressIndicator
import com.expressive.music.ui.theme.ExpressiveCorners
import com.expressive.music.ui.theme.ExpressiveMotion
import com.expressive.music.ui.theme.ScreenBackground
import com.expressive.music.ui.theme.rememberArtworkGradient
import com.expressive.music.util.formatDuration
import kotlinx.coroutines.delay

private enum class PlayerTab(val label: String, val icon: ImageVector) {
    ARTWORK("Обложка", Icons.Default.GraphicEq),
    LYRICS("Текст", Icons.Default.Textsms),
    CLIP("Клип", Icons.Default.OndemandVideo),
    QUEUE("Очередь", Icons.Default.QueueMusic),
    INFO("Инфо", Icons.Default.Info),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    onBack: () -> Unit,
    onArtistClick: (String) -> Unit = {},
    onAlbumClick: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: PlayerViewModel = viewModel(),
) {
    val state by viewModel.playerState.collectAsStateWithLifecycle()
    val lyricsState by viewModel.lyricsState.collectAsStateWithLifecycle()
    val clipState by viewModel.clipState.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    val downloadedIds by viewModel.downloadedIds.collectAsStateWithLifecycle()
    val downloadRows by viewModel.downloadRows.collectAsStateWithLifecycle()
    val radioLoading by viewModel.radioLoading.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle(initialValue = emptyList())
    val sleepFade by viewModel.sleepFade.collectAsStateWithLifecycle(initialValue = true)
    val sleepShake by viewModel.sleepShake.collectAsStateWithLifecycle(initialValue = false)
    val wavySeekBar by viewModel.wavySeekBar.collectAsStateWithLifecycle(initialValue = true)
    val context = LocalContext.current
    val compact = LocalConfiguration.current.screenHeightDp < 700
    val track = state.current

    var tab by remember { mutableStateOf(PlayerTab.ARTWORK) }
    var fullScreenLyrics by remember { mutableStateOf(false) }
    var showPlaylistPicker by remember { mutableStateOf(false) }
    var showSleepTimer by remember { mutableStateOf(false) }
    var showQueueSave by remember { mutableStateOf(false) }
    var queueSaveName by remember { mutableStateOf("Моя очередь") }
    var seekFraction by remember { mutableStateOf<Float?>(null) }
    var queueSwipe by remember(track?.id) { mutableFloatStateOf(0f) }

    ShakeToResumeEffect(
        enabled = state.sleepTimerExpired && sleepShake,
    ) { viewModel.controller.restartAfterSleepTimer() }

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

    val ambientTransition = rememberInfiniteTransition(label = "ambientGlow")
    val ambientRaw by ambientTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "ambientFactor",
    )
    val ambient = if (state.isPlaying) ambientRaw else 0.2f

    val artworkScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1.0f else 0.94f,
        animationSpec = ExpressiveMotion.defaultSpatial(),
        label = "artworkScale",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ScreenBackground),
    ) {
        // High-contrast ambient artwork backdrop with dark readability scrim
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to glowPrimary.copy(alpha = 0.65f),
                        0.45f to glowSecondary.copy(alpha = 0.38f),
                        0.78f to ScreenBackground.copy(alpha = 0.94f),
                        1.0f to ScreenBackground,
                    ),
                ),
            )
            val r1 = size.width * (0.85f + 0.08f * ambient)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        glowPrimary.copy(alpha = 0.36f + 0.10f * ambient),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.26f),
                    radius = r1,
                ),
                radius = r1,
                center = Offset(size.width * 0.5f, size.height * 0.26f),
            )
            // Subtle dark scrim over lower half to guarantee crisp text legibility
            drawRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Black.copy(alpha = 0.16f),
                        0.45f to Color.Black.copy(alpha = 0.30f),
                        0.75f to Color.Black.copy(alpha = 0.62f),
                        1.0f to Color.Black.copy(alpha = 0.78f),
                    ),
                ),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f))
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
                        color = Color.White.copy(alpha = 0.78f),
                    )
                    if (!track?.sourceName.isNullOrBlank()) {
                        Text(
                            text = buildString {
                                append(track?.sourceName.orEmpty())
                                if (track?.isPreview == true) append(" · только 30 сек")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (track != null) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f))
                            .clickable {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, viewModel.buildShareText(track))
                                }
                                context.startActivity(Intent.createChooser(intent, "Поделиться треком"))
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Поделиться",
                            tint = Color.White,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f))
                            .clickable { showPlaylistPicker = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlaylistAdd,
                            contentDescription = "В плейлист",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                }

                val isDownloaded = track != null && downloadedIds.contains(track.id)
                val downloadRow = track?.let { downloadRows[it.id] }
                val downloadRunning = downloadRow?.status == DownloadEntity.STATUS_RUNNING
                val downloadQueued = downloadRow?.status == DownloadEntity.STATUS_QUEUED
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (isDownloaded) MaterialTheme.colorScheme.primaryContainer
                            else Color.White.copy(alpha = 0.12f),
                        )
                        .clickable(
                            enabled = track != null && !isDownloaded && !downloadRunning && !downloadQueued,
                        ) { viewModel.download() },
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        downloadRunning || downloadQueued -> CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(22.dp),
                        )
                        else -> Icon(
                            imageVector = if (isDownloaded) Icons.Default.DownloadDone else Icons.Default.Download,
                            contentDescription = if (isDownloaded) "Скачано" else "Скачать",
                            tint = if (isDownloaded) MaterialTheme.colorScheme.onPrimaryContainer else Color.White,
                            modifier = Modifier.size(21.dp),
                        )
                    }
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

            // Center showcase area (Artwork / Lyrics / Clip / Queue) with smooth M3 Expressive transitions
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        (fadeIn(tween(ExpressiveMotion.DurationMedium1, easing = ExpressiveMotion.EmphasizedDecelerate)) +
                            scaleIn(initialScale = 0.96f, animationSpec = ExpressiveMotion.defaultSpatial()))
                            .togetherWith(fadeOut(tween(ExpressiveMotion.DurationShort3)))
                    },
                    label = "playerTabTransition",
                ) { currentTab ->
                    when (currentTab) {
                        PlayerTab.ARTWORK -> {
                            var dragOffset by remember(track.id) { mutableFloatStateOf(0f) }
                            val animatedDrag by animateFloatAsState(
                                targetValue = dragOffset,
                                animationSpec = ExpressiveMotion.fastSpatial(),
                                label = "artworkSwipeDrag",
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(track.id) {
                                        detectHorizontalDragGestures(
                                            onDragEnd = {
                                                if (dragOffset < -90f) {
                                                    viewModel.controller.next()
                                                } else if (dragOffset > 90f) {
                                                    viewModel.controller.previous()
                                                }
                                                dragOffset = 0f
                                            },
                                            onDragCancel = { dragOffset = 0f },
                                            onHorizontalDrag = { _, dragAmount ->
                                                dragOffset = (dragOffset + dragAmount).coerceIn(-180f, 180f)
                                            },
                                        )
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (track.isVideo) {
                                    VideoTrackSurface(
                                        controller = viewModel.controller,
                                        modifier = Modifier
                                            .fillMaxWidth(0.94f)
                                            .sizeIn(maxWidth = 420.dp, maxHeight = 240.dp)
                                            .aspectRatio(16f / 9f)
                                            .graphicsLayer {
                                                scaleX = artworkScale
                                                scaleY = artworkScale
                                                translationX = animatedDrag * 0.4f
                                            }
                                            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                    )
                                } else AnimatedContent(
                                    targetState = track.artworkUri,
                                    transitionSpec = {
                                        fadeIn(tween(ExpressiveMotion.DurationMedium2))
                                            .togetherWith(fadeOut(tween(ExpressiveMotion.DurationShort4)))
                                    },
                                    label = "artworkCrossfade",
                                ) { artUrl ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(0.84f)
                                            .sizeIn(maxWidth = if (compact) 250.dp else 316.dp, maxHeight = if (compact) 250.dp else 316.dp)
                                            .aspectRatio(1f)
                                            .graphicsLayer {
                                                scaleX = artworkScale
                                                scaleY = artworkScale
                                                translationX = animatedDrag * 0.4f
                                            }
                                            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (artUrl.isNullOrBlank()) {
                                            Icon(
                                                imageVector = Icons.Default.MusicNote,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(72.dp),
                                            )
                                        } else {
                                            AsyncImage(
                                                model = artUrl,
                                                contentDescription = track.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    }
                                }
                            }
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
                            onRemove = { index -> viewModel.controller.removeFromQueue(index) },
                            onSave = {
                                queueSaveName = "Моя очередь"
                                showQueueSave = true
                            },
                            onClear = { viewModel.controller.clearQueue() },
                        )

                        PlayerTab.INFO -> TrackInfoPanel(
                            track = track,
                            isDownloaded = downloadedIds.contains(track.id),
                            onDeleteDownload = { viewModel.removeDownloadedTrack(track) },
                        )
                    }
                }
            }

            // Bottom open, airy, high-contrast controls
            if (!fullScreenLyrics || tab != PlayerTab.LYRICS) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                ) {
                    // Track Title + Artist + Favorite
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .pointerInput(track.id) {
                                    detectVerticalDragGestures(
                                        onDragStart = { queueSwipe = 0f },
                                        onVerticalDrag = { _, dragAmount ->
                                            queueSwipe += dragAmount
                                        },
                                        onDragEnd = {
                                            if (queueSwipe < -70f) tab = PlayerTab.QUEUE
                                            queueSwipe = 0f
                                        },
                                        onDragCancel = { queueSwipe = 0f },
                                    )
                                },
                        ) {
                            Text(
                                text = track.title,
                                style = if (compact) MaterialTheme.typography.titleLarge
                                else MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White,
                                maxLines = 1,
                                modifier = Modifier.basicMarquee(),
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = track.displayArtist,
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.White.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(ExpressiveCorners.Small))
                                    .clickable(enabled = track.artist.isNotBlank()) {
                                        onArtistClick(track.artist)
                                    },
                            )
                            if (!track.album.isNullOrBlank() && !track.albumKey.isNullOrBlank()) {
                                Text(
                                    text = track.displayAlbum,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White.copy(alpha = 0.60f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(ExpressiveCorners.Small))
                                        .clickable { onAlbumClick(track.albumKey.orEmpty()) },
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        // Yandex Music signature: Dislike button
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.10f))
                                .clickable { viewModel.dislikeCurrentTrack() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.ThumbDownOffAlt,
                                contentDescription = "Не нравится",
                                tint = Color.White.copy(alpha = 0.80f),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        val isFav = favoriteIds.contains(track.id)
                        val favBg by animateColorAsState(
                            targetValue = if (isFav) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                Color.White.copy(alpha = 0.12f)
                            },
                            animationSpec = ExpressiveMotion.fastEffects(),
                            label = "playerFavBg",
                        )
                        val favFg by animateColorAsState(
                            targetValue = if (isFav) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                Color.White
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

                    Spacer(modifier = Modifier.height(10.dp))

                    // Wavy Audio Scrubber
                    val duration = state.durationMs.coerceAtLeast(1L)
                    val currentFraction = seekFraction ?: (state.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                    val displayedPosMs = (currentFraction * duration).toLong()

                    if (wavySeekBar) {
                        WavyAudioSlider(
                            value = currentFraction,
                            onValueChange = { seekFraction = it },
                            onValueChangeFinished = {
                                seekFraction?.let { viewModel.controller.seekTo((it * duration).toLong()) }
                                seekFraction = null
                            },
                            isPlaying = state.isPlaying,
                            activeColor = MaterialTheme.colorScheme.primary,
                            trackColor = Color.White.copy(alpha = 0.24f),
                        )
                    } else {
                        Slider(
                            value = currentFraction,
                            onValueChange = { seekFraction = it },
                            onValueChangeFinished = {
                                seekFraction?.let { viewModel.controller.seekTo((it * duration).toLong()) }
                                seekFraction = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatDuration(displayedPosMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.80f),
                        )
                        Text(
                            text = if (track.isLive) "ЭФИР" else formatDuration(state.durationMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.80f),
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Transport Controls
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
                            iconSize = 32.dp,
                        )
                        val timerBadge = when {
                            state.sleepTimerExpired -> "сон"
                            state.sleepTimerEndOfTrack -> "конец"
                            state.sleepTimerRemainingMs != null ->
                                formatDuration(state.sleepTimerRemainingMs ?: 0L)
                            else -> null
                        }
                        ExpressivePlayButton(
                            isPlaying = state.isPlaying,
                            onClick = { viewModel.controller.togglePlayPause() },
                            onLongClick = { showSleepTimer = true },
                            badge = timerBadge,
                            size = if (compact) 64.dp else 72.dp,
                            iconSize = if (compact) 32.dp else 36.dp,
                        )
                        ControlIconButton(
                            icon = Icons.Default.SkipNext,
                            active = false,
                            contentDescription = "Следующий",
                            onClick = { viewModel.controller.next() },
                            iconSize = 32.dp,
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

                    // Quick Utility Pills (Track Radio, Sleep Timer & Speed)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        UtilityPill(
                            icon = Icons.Default.AutoAwesome,
                            label = if (radioLoading) "Волна…" else "Волна",
                            active = radioLoading,
                            onClick = { viewModel.startTrackRadio() },
                            modifier = Modifier.weight(1f),
                        )
                        UtilityPill(
                            icon = Icons.Default.Bedtime,
                            label = when {
                                state.sleepTimerExpired -> "Разбудить"
                                state.sleepTimerEndOfTrack -> "До конца"
                                state.sleepTimerRemainingMs != null ->
                                    formatDuration(state.sleepTimerRemainingMs ?: 0L)
                                else -> "Сон"
                            },
                            active = state.sleepTimerRemainingMs != null ||
                                state.sleepTimerEndOfTrack || state.sleepTimerExpired,
                            onClick = {
                                if (state.sleepTimerExpired) {
                                    viewModel.controller.restartAfterSleepTimer()
                                } else {
                                    showSleepTimer = true
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        UtilityPill(
                            icon = Icons.Default.Speed,
                            label = "${state.playbackSpeed}x",
                            active = state.playbackSpeed != 1f,
                            onClick = { viewModel.controller.cyclePlaybackSpeed() },
                            modifier = Modifier.weight(0.85f),
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Clean, 100% readable 4-mode dock (Icon above Label — never truncates!)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(ExpressiveCorners.LargeIncreased))
                            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        PlayerTab.entries.forEach { item ->
                            val selected = tab == item
                            val bg by animateColorAsState(
                                targetValue = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    Color.Transparent
                                },
                                animationSpec = ExpressiveMotion.fastEffects(),
                                label = "modeBg${item.name}",
                            )
                            val fg by animateColorAsState(
                                targetValue = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    Color.White.copy(alpha = 0.78f)
                                },
                                animationSpec = ExpressiveMotion.fastEffects(),
                                label = "modeFg${item.name}",
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(ExpressiveCorners.Large))
                                    .background(bg)
                                    .clickable {
                                        if (item == PlayerTab.CLIP) fullScreenLyrics = false
                                        tab = item
                                    }
                                    .padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = item.label,
                                    tint = fg,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = item.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = fg,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))
                }
            }
        }
    }

    if (showPlaylistPicker && track != null) {
        PlaylistPickerDialog(
            playlists = playlists,
            onPick = { playlistId ->
                viewModel.addToPlaylist(playlistId, track)
                showPlaylistPicker = false
            },
            onCreate = { name ->
                viewModel.createPlaylistAndAdd(name, track)
                showPlaylistPicker = false
            },
            onDismiss = { showPlaylistPicker = false },
        )
    }

    if (showQueueSave) {
        AlertDialog(
            onDismissRequest = { showQueueSave = false },
            shape = RoundedCornerShape(ExpressiveCorners.ExtraLarge),
            title = { Text("Сохранить очередь") },
            text = {
                OutlinedTextField(
                    value = queueSaveName,
                    onValueChange = { queueSaveName = it },
                    singleLine = true,
                    label = { Text("Название плейлиста") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.saveQueueAsPlaylist(queueSaveName.trim())
                        showQueueSave = false
                    },
                    enabled = queueSaveName.isNotBlank(),
                ) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { showQueueSave = false }) { Text("Отмена") }
            },
        )
    }

    if (showSleepTimer) {
        SleepTimerSheet(
            remainingMs = state.sleepTimerRemainingMs,
            endOfTrackActive = state.sleepTimerEndOfTrack,
            expired = state.sleepTimerExpired,
            fade = sleepFade,
            shake = sleepShake,
            onDismiss = { showSleepTimer = false },
            onSet = { minutes ->
                viewModel.controller.setSleepTimer(minutes)
                showSleepTimer = false
            },
            onSetEndOfTrack = {
                viewModel.controller.setSleepTimerEndOfTrack()
                showSleepTimer = false
            },
            onToggleFade = viewModel::setSleepFade,
            onToggleShake = viewModel::setSleepShake,
            onResume = {
                viewModel.controller.restartAfterSleepTimer()
                showSleepTimer = false
            },
            onCancelTimer = {
                viewModel.controller.setSleepTimer(null)
                showSleepTimer = false
            },
        )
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
            Color.White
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
            Color.White.copy(alpha = 0.11f)
        },
        animationSpec = ExpressiveMotion.fastEffects(),
        label = "utilPillBg",
    )
    val fg by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            Color.White.copy(alpha = 0.88f)
        },
        animationSpec = ExpressiveMotion.fastEffects(),
        label = "utilPillFg",
    )
    Row(
        modifier = modifier
            .height(38.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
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
            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
            .background(Color(0xFF0E1017)),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(
                        primaryColor.copy(alpha = 0.72f),
                        secondaryColor.copy(alpha = 0.52f),
                        Color(0xFF0C0E13),
                    ),
                ),
            )
            val r = size.width * (0.72f + 0.14f * ambient)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primaryColor.copy(alpha = 0.28f + 0.12f * ambient), Color.Transparent),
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
                    Text("Ищем синхронизированный текст…", color = Color.White.copy(alpha = 0.85f))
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
                        color = Color.White.copy(alpha = 0.76f),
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
                                isPast -> Color.White.copy(alpha = 0.42f)
                                else -> Color.White.copy(alpha = 0.72f)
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
                                color = Color.White.copy(alpha = 0.94f),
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
                                    .background(Color.White.copy(alpha = 0.94f))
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
                                    .background(Color.White.copy(alpha = 0.20f))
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
                                color = Color.White.copy(alpha = 0.65f),
                            )
                        }
                    }
                }
            }
        }

        IconButton(
            onClick = onToggleFullScreen,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.36f)),
        ) {
            Icon(
                imageVector = if (fullScreen) Icons.Default.CloseFullscreen else Icons.Default.OpenInFull,
                contentDescription = if (fullScreen) "Свернуть текст" else "На весь экран",
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
        }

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

/**
 * Нативный HD-плеер видеоклипов на ExoPlayer + TextureView (без ошибок встраивания WebView).
 */
@Composable
private fun YouTubeClipPanel(
    clipState: ClipUiState,
    onRetry: () -> Unit,
) {
    val context = LocalContext.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        when {
            clipState.loading -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Загружаем HD-клип…",
                        color = Color.White.copy(alpha = 0.80f),
                    )
                }
            }

            !clipState.streamUrl.isNullOrBlank() -> {
                val streamUrl = clipState.streamUrl
                val videoPlayer = remember(streamUrl) {
                    val httpFactory = DefaultHttpDataSource.Factory()
                        .setUserAgent(Http.BROWSER_USER_AGENT)
                        .setDefaultRequestProperties(
                            mapOf(
                                "Referer" to "https://www.youtube.com/",
                                "Origin" to "https://www.youtube.com",
                            ),
                        )
                    ExoPlayer.Builder(context)
                        .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
                        .build()
                        .apply {
                            setMediaItem(MediaItem.fromUri(streamUrl))
                            repeatMode = Player.REPEAT_MODE_ONE
                            playWhenReady = true
                            prepare()
                        }
                }
                var isPlaying by remember(streamUrl) { mutableStateOf(true) }
                var muted by remember(streamUrl) { mutableStateOf(false) }
                var positionMs by remember(streamUrl) { mutableLongStateOf(0L) }
                var durationMs by remember(streamUrl) { mutableLongStateOf(1L) }

                DisposableEffect(videoPlayer) {
                    val listener = object : Player.Listener {
                        override fun onIsPlayingChanged(playing: Boolean) {
                            isPlaying = playing
                        }
                    }
                    videoPlayer.addListener(listener)
                    onDispose {
                        videoPlayer.removeListener(listener)
                        videoPlayer.release()
                    }
                }

                LaunchedEffect(videoPlayer) {
                    while (true) {
                        positionMs = videoPlayer.currentPosition.coerceAtLeast(0L)
                        durationMs = videoPlayer.duration.takeIf { it > 0L } ?: 1L
                        delay(500L)
                    }
                }

                AndroidView(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable {
                            if (videoPlayer.isPlaying) videoPlayer.pause() else videoPlayer.play()
                        },
                    factory = { ctx ->
                        TextureView(ctx).also { tv ->
                            videoPlayer.setVideoTextureView(tv)
                        }
                    },
                    update = { tv ->
                        videoPlayer.setVideoTextureView(tv)
                    },
                )

                // Top-right controls: Mute & Open in YouTube
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .clickable {
                                muted = !muted
                                videoPlayer.volume = if (muted) 0f else 1f
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                            contentDescription = "Звук",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    clipState.videoId?.let { vid ->
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f))
                                .clickable {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$vid"))
                                        )
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.OpenInNew,
                                contentDescription = "Открыть в YouTube",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                // Bottom play/pause + wavy progress bar overlay
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.52f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .clickable {
                                if (videoPlayer.isPlaying) videoPlayer.pause() else videoPlayer.play()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Пауза" else "Играть",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    WavyProgressIndicator(
                        progress = (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                        isAnimating = isPlaying,
                        strokeWidth = 3.dp,
                        amplitude = 2.dp,
                        activeColor = MaterialTheme.colorScheme.primary,
                        trackColor = Color.White.copy(alpha = 0.25f),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = formatDuration(positionMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                    )
                }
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
                        color = Color.White,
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
    onRemove: (Int) -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(queue, query) {
        if (query.isBlank()) {
            queue.withIndex().toList()
        } else {
            queue.withIndex().filter { (_, track) ->
                track.title.contains(query, ignoreCase = true) ||
                    track.artist.contains(query, ignoreCase = true) ||
                    track.album.orEmpty().contains(query, ignoreCase = true)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
            .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f)),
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
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Очередь · ${queue.size}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onSave) {
                        Icon(
                            imageVector = Icons.Default.Save,
                            contentDescription = "Сохранить очередь в плейлист",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    IconButton(onClick = onClear) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Очистить очередь",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    singleLine = true,
                    shape = RoundedCornerShape(ExpressiveCorners.Large),
                    placeholder = { Text("Поиск в очереди") },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (query.isNotBlank()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Очистить")
                            }
                        }
                    },
                )
                Spacer(modifier = Modifier.height(6.dp))
            }
            itemsIndexed(
                filtered,
                key = { _, item -> "${item.index}-${item.value.id}" },
            ) { _, item ->
                val index = item.index
                val track = item.value
                TrackRow(
                    track = track,
                    onClick = { onSelect(index) },
                    isCurrent = index == currentIndex,
                    isPlaying = isPlaying && index == currentIndex,
                    modifier = Modifier.padding(vertical = 2.dp),
                    trailing = {
                        if (index != currentIndex) {
                            IconButton(onClick = { onRemove(index) }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Убрать из очереди",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    },
                )
            }
            if (filtered.isEmpty()) {
                item {
                    Text(
                        text = "Ничего не найдено",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackInfoPanel(
    track: Track,
    isDownloaded: Boolean,
    onDeleteDownload: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
            .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.90f)),
        contentPadding = PaddingValues(16.dp),
    ) {
        item {
            Text(
                text = "Информация о треке",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(10.dp))
            TrackInfoContent(track = track)
            if (isDownloaded) {
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = { confirmDelete = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(ExpressiveCorners.Large),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Удалить скачанное")
                }
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = "Удалить скачанный трек?",
            message = "Файл будет удалён с устройства. Если трек не сохранён в избранном или плейлистах, он исчезнет из медиатеки.",
            onConfirm = {
                confirmDelete = false
                onDeleteDownload()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SleepTimerSheet(
    remainingMs: Long?,
    endOfTrackActive: Boolean,
    expired: Boolean,
    fade: Boolean,
    shake: Boolean,
    onDismiss: () -> Unit,
    onSet: (Int) -> Unit,
    onSetEndOfTrack: () -> Unit,
    onToggleFade: (Boolean) -> Unit,
    onToggleShake: (Boolean) -> Unit,
    onResume: () -> Unit,
    onCancelTimer: () -> Unit,
) {
    val presets = listOf(15, 30, 45, 60, 90, 120)
    var customMinutes by remember { mutableFloatStateOf(25f) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(
            topStart = ExpressiveCorners.ExtraLarge,
            topEnd = ExpressiveCorners.ExtraLarge,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Bedtime,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column {
                    Text(
                        text = "Таймер сна",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Black,
                    )
                    Text(
                        text = when {
                            expired -> "Музыка остановлена. Встряхните телефон или нажмите «Продолжить»"
                            endOfTrackActive -> "Остановится после текущего трека"
                            remainingMs != null -> "Осталось ${formatDuration(remainingMs)}"
                            else -> "Музыка плавно остановится сама"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (expired) {
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onResume,
                    modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape,
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Продолжить и перезапустить таймер")
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = "Быстрый выбор",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(8.dp))
            presets.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { minutes ->
                        Chip(
                            label = "$minutes мин",
                            selected = false,
                            onClick = { onSet(minutes) },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            Chip(
                label = "До конца трека",
                selected = endOfTrackActive,
                onClick = onSetEndOfTrack,
            )

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Своё время",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${customMinutes.toInt()} мин",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = customMinutes,
                onValueChange = { customMinutes = it },
                valueRange = 5f..180f,
                steps = 34,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (remainingMs != null || endOfTrackActive || expired) {
                    FilledTonalButton(
                        onClick = onCancelTimer,
                        modifier = Modifier.weight(1f),
                        shape = CircleShape,
                    ) {
                        Text("Выключить")
                    }
                }
                Button(
                    onClick = { onSet(customMinutes.toInt()) },
                    modifier = Modifier.weight(1f),
                    shape = CircleShape,
                ) {
                    Icon(
                        imageVector = Icons.Default.Bedtime,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Запустить")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Плавное затухание",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Последние 15 секунд звук уходит в тишину",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = fade, onCheckedChange = onToggleFade)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Встряхнуть, чтобы вернуть музыку",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Работает после срабатывания таймера",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = shake, onCheckedChange = onToggleShake)
            }

            Spacer(modifier = Modifier.height(4.dp))
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text("Закрыть")
            }
        }
    }
}


@Composable
private fun VideoTrackSurface(
    controller: PlayerController,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        factory = { context -> TextureView(context) },
        modifier = modifier,
        update = { view -> controller.setVideoTextureView(view) },
    )
    DisposableEffect(controller) {
        onDispose { controller.clearVideoTextureView() }
    }
}
