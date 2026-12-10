package com.expressive.music.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.expressive.music.data.model.Track
import com.expressive.music.ui.theme.ExpressiveCorners
import com.expressive.music.ui.theme.ExpressiveMotion
import com.expressive.music.util.formatDuration
import kotlin.math.PI
import kotlin.math.sin

/** Обложка с тональным фолбэком по шкале скруглений Material 3. */
@Composable
fun Artwork(
    url: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = ExpressiveCorners.Small,
    size: Dp = 48.dp,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNullOrBlank()) {
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(size * 0.44f),
            )
        } else {
            var model by remember(url) { mutableStateOf(url) }
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onError = {
                    // maxresdefault есть не у всех видео — мягко откатываемся на hqdefault.
                    if (model.contains("maxresdefault")) {
                        model = model.replace("maxresdefault", "hqdefault")
                    }
                },
            )
        }
    }
}

/** Выразительный заголовок раздела с pill-кнопкой действия. */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (actionLabel != null && onAction != null) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable(onClick = onAction)
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/**
 * Основной элемент списка треков.
 * Внешнее скругление 16dp + padding 8dp -> концентрическое внутреннее скругление обложки 8dp.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    isPlaying: Boolean = false,
    isCurrent: Boolean = false,
    isSelected: Boolean = false,
    index: Int? = null,
    subtitle: String? = null,
    trailing: @Composable () -> Unit = { DefaultMoreIcon() },
) {
    val containerColor by animateColorAsState(
        targetValue = when {
            isSelected -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
            isCurrent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            else -> Color.Transparent
        },
        animationSpec = ExpressiveMotion.fastEffects(),
        label = "trackRowBg",
    )
    val titleColor by animateColorAsState(
        targetValue = if (isCurrent) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = ExpressiveMotion.fastEffects(),
        label = "trackRowTitle",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .clip(RoundedCornerShape(ExpressiveCorners.Large))
            .background(containerColor)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index != null) {
            Box(
                modifier = Modifier.width(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isCurrent) {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                } else {
                    Text(
                        text = (index + 1).toString(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
        } else {
            Box(contentAlignment = Alignment.Center) {
                Artwork(
                    url = track.artworkUri,
                    size = 48.dp,
                    cornerRadius = ExpressiveCorners.concentric(ExpressiveCorners.Large, 8.dp),
                )
                if (isCurrent && isPlaying) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(ExpressiveCorners.Small))
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.basicMarquee(),
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle ?: track.displayArtist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        if (!track.isLive && track.durationMs != null) {
            Text(
                text = formatDuration(track.durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        if (track.isPreview) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.tertiaryContainer)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            ) {
                Text(
                    text = "30 сек",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
        }
        trailing()
    }
}

@Composable
fun DefaultMoreIcon() {
    Icon(
        imageVector = Icons.Default.MoreVert,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(20.dp),
    )
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp),
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        if (subtitle != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * M3 Expressive morphing Play/Pause button:
 * Smoothly morphs between Circle (paused) and rounded squircle (playing) using FastSpatial spring.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExpressivePlayButton(
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    badge: String? = null,
    size: Dp = 68.dp,
    iconSize: Dp = 34.dp,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
) {
    val cornerRadius by animateDpAsState(
        targetValue = if (isPlaying) size * 0.30f else size * 0.50f,
        animationSpec = ExpressiveMotion.fastSpatial(),
        label = "playMorphCorner",
    )
    val bgColor by animateColorAsState(
        targetValue = containerColor,
        animationSpec = ExpressiveMotion.fastEffects(),
        label = "playMorphBg",
    )

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(bgColor)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
            contentDescription = if (isPlaying) "Пауза" else "Играть",
            tint = contentColor,
            modifier = Modifier.size(iconSize),
        )
        if (!badge.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 4.dp)
                    .clip(CircleShape)
                    .background(contentColor.copy(alpha = 0.16f))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Круглая/пилюльная кнопка действия с тональной заливкой и touch target >= 48dp. */
@Composable
fun RoundPlayerButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    background: Color = MaterialTheme.colorScheme.primary,
    tint: Color = MaterialTheme.colorScheme.onPrimary,
    iconSize: Dp = 28.dp,
) {
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .size(size)
            .clip(CircleShape)
            .background(background)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * Official M3 Expressive Connected Button Group:
 * - Exact 2dp inter-button gap
 * - Outer corners are pill (50%), inner corners are 8dp (corner-small)
 * - Selected button morphs smoothly into a full pill with leading checkmark and tonal highlight
 */
data class ConnectedGroupItem(
    val id: String,
    val label: String,
    val icon: ImageVector? = null,
)

@Composable
fun ConnectedButtonGroup(
    items: List<ConnectedGroupItem>,
    selectedId: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    scrollable: Boolean = false,
    showCheckmark: Boolean = true,
    activeContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    activeContentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    inactiveContainerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    inactiveContentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val rowModifier = if (scrollable) {
        modifier.horizontalScroll(rememberScrollState())
    } else {
        modifier.fillMaxWidth()
    }

    Row(
        modifier = rowModifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, item ->
            val selected = item.id == selectedId
            val isFirst = index == 0
            val isLast = index == items.lastIndex

            val startRadius by animateDpAsState(
                targetValue = if (selected || isFirst) 24.dp else ExpressiveCorners.Small,
                animationSpec = ExpressiveMotion.fastSpatial(),
                label = "connStart$index",
            )
            val endRadius by animateDpAsState(
                targetValue = if (selected || isLast) 24.dp else ExpressiveCorners.Small,
                animationSpec = ExpressiveMotion.fastSpatial(),
                label = "connEnd$index",
            )
            val bg by animateColorAsState(
                targetValue = if (selected) activeContainerColor else inactiveContainerColor,
                animationSpec = ExpressiveMotion.fastEffects(),
                label = "connBg$index",
            )
            val fg by animateColorAsState(
                targetValue = if (selected) activeContentColor else inactiveContentColor,
                animationSpec = ExpressiveMotion.fastEffects(),
                label = "connFg$index",
            )

            val shape = RoundedCornerShape(
                topStart = startRadius,
                bottomStart = startRadius,
                topEnd = endRadius,
                bottomEnd = endRadius,
            )

            Row(
                modifier = (if (scrollable) Modifier else Modifier.weight(1f))
                    .defaultMinSize(minHeight = 40.dp)
                    .clip(shape)
                    .background(bg)
                    .clickable { onSelect(item.id) }
                    .padding(horizontal = if (scrollable) 16.dp else 10.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showCheckmark && item.icon == null) {
                    AnimatedVisibility(
                        visible = selected,
                        enter = fadeIn(tween(ExpressiveMotion.DurationShort3)) + expandHorizontally(),
                        exit = fadeOut(tween(ExpressiveMotion.DurationShort2)) + shrinkHorizontally(),
                    ) {
                        Row {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = fg,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                    }
                } else if (item.icon != null) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(18.dp),
                    )
                    if (item.label.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                }
                if (item.label.isNotEmpty()) {
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Стандартная M3 Expressive pill-кнопка фильтра (corner-full) с плавным переходом цвета. */
@Composable
fun Chip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val background by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = ExpressiveMotion.fastEffects(),
        label = "chipBg",
    )
    val content by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = ExpressiveMotion.fastEffects(),
        label = "chipFg",
    )
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(CircleShape)
            .background(background)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedVisibility(
            visible = selected,
            enter = fadeIn(tween(ExpressiveMotion.DurationShort3)) + expandHorizontally(),
            exit = fadeOut(tween(ExpressiveMotion.DurationShort2)) + shrinkHorizontally(),
        ) {
            Row {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = content,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
        }
        Text(text = label, style = MaterialTheme.typography.labelLarge, color = content)
    }
}

/**
 * M3 Expressive Wavy / Snake Linear Progress Indicator.
 * Active segment renders a smooth organic sine wave; inactive segment is a clean rounded track
 * with the official M3 stop indicator dot.
 */
@Composable
fun WavyProgressIndicator(
    progress: Float,
    modifier: Modifier = Modifier,
    isAnimating: Boolean = true,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    strokeWidth: Dp = 3.5.dp,
    amplitude: Dp = 2.5.dp,
    wavelength: Dp = 24.dp,
) {
    val clamped = progress.coerceIn(0f, 1f)
    val infinite = rememberInfiniteTransition(label = "wavyProgress")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wavyPhase",
    )
    val waveFactor by animateFloatAsState(
        targetValue = if (isAnimating) 1f else 0f,
        animationSpec = ExpressiveMotion.defaultSpatial(),
        label = "wavyAmpFactor",
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height((amplitude * 2 + strokeWidth + 2.dp).coerceAtLeast(10.dp)),
    ) {
        val cy = size.height / 2f
        val strokePx = strokeWidth.toPx()
        val ampPx = amplitude.toPx() * waveFactor
        val waveLenPx = wavelength.toPx().coerceAtLeast(8f)
        val activeEndX = (size.width * clamped).coerceIn(0f, size.width)
        val gapPx = strokePx * 1.5f

        // Inactive track
        val trackStartX = (activeEndX + gapPx).coerceAtMost(size.width)
        if (trackStartX < size.width - strokePx) {
            drawLine(
                color = trackColor,
                start = Offset(trackStartX, cy),
                end = Offset(size.width - strokePx / 2f, cy),
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )
            // Official M3 stop indicator dot
            drawCircle(
                color = activeColor,
                radius = strokePx * 0.45f,
                center = Offset(size.width - strokePx / 2f, cy),
            )
        }

        // Active wavy path
        if (activeEndX > 1f) {
            val path = Path()
            val stepPx = 3f
            var x = strokePx / 2f
            var first = true
            while (x <= activeEndX) {
                val y = cy + sin((x / waveLenPx) * 2f * PI.toFloat() - phase) * ampPx
                if (first) {
                    path.moveTo(x, y)
                    first = false
                } else {
                    path.lineTo(x, y)
                }
                x += stepPx
            }
            val endY = cy + sin((activeEndX / waveLenPx) * 2f * PI.toFloat() - phase) * ampPx
            if (first) path.moveTo(activeEndX, endY) else path.lineTo(activeEndX, endY)

            drawPath(
                path = path,
                color = activeColor,
                style = Stroke(
                    width = strokePx,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
    }
}

/**
 * Interactive M3 Expressive Wavy Audio Scrubber.
 * Features a sine-wave active track when playing (smoothly flattens when paused),
 * straight inactive track with stop indicator, and a vertical pill thumb that expands on drag.
 */
@Composable
fun WavyAudioSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = Color.White.copy(alpha = 0.22f),
) {
    val clamped = value.coerceIn(0f, 1f)
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(clamped) }

    val infinite = rememberInfiniteTransition(label = "wavySlider")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "sliderPhase",
    )
    val waveFactor by animateFloatAsState(
        targetValue = if (isPlaying && !dragging) 1f else 0f,
        animationSpec = ExpressiveMotion.defaultSpatial(),
        label = "sliderWaveFactor",
    )
    val thumbWidth by animateDpAsState(
        targetValue = if (dragging) 6.dp else 4.dp,
        animationSpec = ExpressiveMotion.fastSpatial(),
        label = "sliderThumbW",
    )
    val thumbHeight by animateDpAsState(
        targetValue = if (dragging) 30.dp else 24.dp,
        animationSpec = ExpressiveMotion.fastSpatial(),
        label = "sliderThumbH",
    )

    val displayed = if (dragging) dragFraction else clamped

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    onValueChange(frac)
                    onValueChangeFinished()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        dragFraction = frac
                        onValueChange(frac)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        dragFraction = frac
                        onValueChange(frac)
                    },
                    onDragEnd = {
                        dragging = false
                        onValueChangeFinished()
                    },
                    onDragCancel = {
                        dragging = false
                        onValueChangeFinished()
                    },
                )
            },
    ) {
        val cy = size.height / 2f
        val thumbW = thumbWidth.toPx()
        val thumbH = thumbHeight.toPx()
        val strokePx = 4.dp.toPx()
        val ampPx = 3.dp.toPx() * waveFactor
        val waveLenPx = 28.dp.toPx()
        val pad = thumbW / 2f + 2.dp.toPx()
        val usableWidth = (size.width - pad * 2f).coerceAtLeast(1f)
        val thumbX = pad + usableWidth * displayed
        val thumbGap = thumbW / 2f + 5.dp.toPx()

        // Active wavy track
        val activeEndX = (thumbX - thumbGap).coerceAtLeast(pad)
        if (activeEndX > pad + 1f) {
            val path = Path()
            val stepPx = 3f
            var x = pad
            var first = true
            while (x <= activeEndX) {
                val y = cy + sin(((x - pad) / waveLenPx) * 2f * PI.toFloat() - phase) * ampPx
                if (first) {
                    path.moveTo(x, y)
                    first = false
                } else {
                    path.lineTo(x, y)
                }
                x += stepPx
            }
            val endY = cy + sin(((activeEndX - pad) / waveLenPx) * 2f * PI.toFloat() - phase) * ampPx
            if (first) path.moveTo(activeEndX, endY) else path.lineTo(activeEndX, endY)

            drawPath(
                path = path,
                color = activeColor,
                style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }

        // Inactive straight track + stop indicator
        val inactiveStartX = (thumbX + thumbGap).coerceAtMost(size.width - pad)
        if (inactiveStartX < size.width - pad - 1f) {
            drawLine(
                color = trackColor,
                start = Offset(inactiveStartX, cy),
                end = Offset(size.width - pad, cy),
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = activeColor.copy(alpha = 0.7f),
                radius = strokePx * 0.45f,
                center = Offset(size.width - pad, cy),
            )
        }

        // M3 Expressive vertical pill thumb
        drawRoundRect(
            color = activeColor,
            topLeft = Offset(thumbX - thumbW / 2f, cy - thumbH / 2f),
            size = Size(thumbW, thumbH),
            cornerRadius = CornerRadius(thumbW / 2f, thumbW / 2f),
        )
    }
}

@Composable
fun DividerThin(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    )
}
