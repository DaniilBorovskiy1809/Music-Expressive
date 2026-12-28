package com.expressive.music.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.music.data.db.DownloadEntity
import com.expressive.music.data.model.Playlist
import com.expressive.music.data.model.Track
import com.expressive.music.data.repo.DownloadPrompt
import com.expressive.music.data.source.DownloadKind
import com.expressive.music.data.source.DownloadOption
import com.expressive.music.data.source.StreamInspector
import com.expressive.music.data.source.StreamProbe
import com.expressive.music.data.source.StreamQuality
import com.expressive.music.data.source.YandexMusicSource
import com.expressive.music.ui.LocalAlbumNavigation
import com.expressive.music.ui.LocalApp
import com.expressive.music.ui.theme.ExpressiveCorners
import com.expressive.music.util.FileShare
import com.expressive.music.util.ShareableAudio
import com.expressive.music.util.TrackLinks
import com.expressive.music.util.formatDuration
import java.util.Locale
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** Контекстное меню строки трека: очередь, загрузка, избранное, плейлист. */
@Composable
fun TrackActionsMenu(
    track: Track,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onDownload: (() -> Unit)? = null,
    onToggleFavorite: (() -> Unit)? = null,
    onAddToPlaylist: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onRemoveFromLibrary: (() -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    var showYandexPicker by remember { mutableStateOf(false) }
    val navigateToAlbum = LocalAlbumNavigation.current
    val albumKey = track.albumKey
    val container = LocalApp.current
    val scope = rememberCoroutineScope()
    val downloadRow by remember(container, track.id) {
        container?.downloads?.observeTrack(track.id) ?: flowOf(null)
    }.collectAsStateWithLifecycle(initialValue = null)
    val downloadBusy = downloadRow?.status == DownloadEntity.STATUS_QUEUED ||
        downloadRow?.status == DownloadEntity.STATUS_RUNNING
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val links = remember(track) { TrackLinks.of(track) }

    fun copyLink(label: String, url: String) {
        clipboard.setText(AnnotatedString(url))
        Toast.makeText(context, "$label скопирована", Toast.LENGTH_SHORT).show()
    }

    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = "Действия",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = RoundedCornerShape(ExpressiveCorners.Large),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            DropdownMenuItem(
                text = { Text("Воспроизвести следующим") },
                leadingIcon = { Icon(Icons.Default.PlaylistAdd, contentDescription = null) },
                onClick = { expanded = false; onPlayNext() },
            )
            DropdownMenuItem(
                text = { Text("Добавить в очередь") },
                leadingIcon = { Icon(Icons.Default.Add, contentDescription = null) },
                onClick = { expanded = false; onAddToQueue() },
            )
            if (!albumKey.isNullOrBlank()) {
                DropdownMenuItem(
                    text = { Text("Перейти к альбому") },
                    leadingIcon = { Icon(Icons.Default.Album, contentDescription = null) },
                    onClick = {
                        expanded = false
                        navigateToAlbum(albumKey)
                    },
                )
            }
            links.track?.let { url ->
                DropdownMenuItem(
                    text = { Text("Скопировать ссылку на трек") },
                    leadingIcon = { Icon(Icons.Default.Link, contentDescription = null) },
                    onClick = {
                        expanded = false
                        copyLink("Ссылка на трек", url)
                    },
                )
            }
            links.album?.let { url ->
                DropdownMenuItem(
                    text = { Text("Скопировать ссылку на альбом") },
                    leadingIcon = { Icon(Icons.Default.Album, contentDescription = null) },
                    onClick = {
                        expanded = false
                        copyLink("Ссылка на альбом", url)
                    },
                )
            }
            links.artist?.let { url ->
                DropdownMenuItem(
                    text = { Text("Скопировать ссылку на исполнителя") },
                    leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                    onClick = {
                        expanded = false
                        copyLink("Ссылка на исполнителя", url)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text("Информация о треке") },
                leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                onClick = { expanded = false; showInfo = true },
            )
            FileShare.localUriFor(track, downloadRow)?.let { shareUri ->
                DropdownMenuItem(
                    text = { Text("Отправить файл") },
                    leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                    onClick = {
                        expanded = false
                        scope.launch {
                            FileShare.shareTracks(
                                context,
                                listOf(
                                    ShareableAudio(
                                        title = track.title,
                                        artist = track.displayArtist,
                                        localUri = shareUri,
                                    ),
                                ),
                            )
                        }
                    },
                )
            }
            if (onAddToPlaylist != null) {
                DropdownMenuItem(
                    text = { Text("Добавить в плейлист") },
                    leadingIcon = { Icon(Icons.Default.MusicNote, contentDescription = null) },
                    onClick = { expanded = false; onAddToPlaylist() },
                )
            }
            if (
                track.sourceId == YandexMusicSource.SOURCE_ID &&
                container?.yandexPlaylists?.isConnected == true
            ) {
                DropdownMenuItem(
                    text = { Text("Добавить в плейлист Яндекса") },
                    leadingIcon = { Icon(Icons.Default.PlaylistAdd, contentDescription = null) },
                    onClick = { expanded = false; showYandexPicker = true },
                )
            }
            if (onDownload != null) {
                val running = downloadRow?.status == DownloadEntity.STATUS_RUNNING
                DropdownMenuItem(
                    enabled = !downloadBusy,
                    text = {
                        Column {
                            Text(downloadMenuLabel(downloadRow))
                            if (running) {
                                LinearProgressIndicator(
                                    progress = { (downloadRow?.progress ?: 0).coerceIn(0, 100) / 100f },
                                    modifier = Modifier
                                        .padding(top = 6.dp)
                                        .fillMaxWidth(),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                )
                            }
                        }
                    },
                    leadingIcon = {
                        when {
                            downloadRow?.status == DownloadEntity.STATUS_DONE ->
                                Icon(Icons.Default.DownloadDone, contentDescription = null)
                            running -> CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                            else -> Icon(Icons.Default.Download, contentDescription = null)
                        }
                    },
                    onClick = { expanded = false; onDownload() },
                )
            }
            if (onToggleFavorite != null) {
                DropdownMenuItem(
                    text = { Text("Изменить избранное") },
                    leadingIcon = { Icon(Icons.Default.FavoriteBorder, contentDescription = null) },
                    onClick = { expanded = false; onToggleFavorite() },
                )
            }
            if (downloadRow?.status == DownloadEntity.STATUS_DONE) {
                DropdownMenuItem(
                    text = { Text("Удалить скачанное", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                    },
                    onClick = {
                        expanded = false
                        scope.launch { container?.downloads?.remove(track.id) }
                    },
                )
            }
            if (onRemoveFromLibrary != null) {
                DropdownMenuItem(
                    text = { Text("Убрать из медиатеки", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                    },
                    onClick = { expanded = false; onRemoveFromLibrary() },
                )
            }
            if (onDelete != null) {
                DropdownMenuItem(
                    text = { Text("Удалить", color = MaterialTheme.colorScheme.error) },
                    leadingIcon = {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                    },
                    onClick = { expanded = false; onDelete() },
                )
            }
        }

        if (showInfo) {
            TrackInfoDialog(track = track, onDismiss = { showInfo = false })
        }

        if (showYandexPicker) {
            YandexPlaylistPickerDialog(
                track = track,
                onDismiss = { showYandexPicker = false },
            )
        }
    }
}

/** Компактная кнопка загрузки: очередь, прогресс и готовое состояние видны сразу. */
@Composable
fun DownloadIconButton(
    track: Track,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = LocalApp.current
    val row by remember(container, track.id) {
        container?.downloads?.observeTrack(track.id) ?: flowOf(null)
    }.collectAsStateWithLifecycle(initialValue = null)
    val busy = row?.status == DownloadEntity.STATUS_QUEUED ||
        row?.status == DownloadEntity.STATUS_RUNNING

    IconButton(
        onClick = onDownload,
        enabled = !busy && row?.status != DownloadEntity.STATUS_DONE,
        modifier = modifier,
    ) {
        when {
            row?.status == DownloadEntity.STATUS_DONE -> Icon(
                imageVector = Icons.Default.DownloadDone,
                contentDescription = "Скачано",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            row?.status == DownloadEntity.STATUS_RUNNING -> CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
            )
            row?.status == DownloadEntity.STATUS_QUEUED -> CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> Icon(
                imageVector = Icons.Default.Download,
                contentDescription = "Скачать",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** Подробная информация об источнике и фактическом качестве потока. */
@Composable
fun TrackInfoDialog(track: Track, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(ExpressiveCorners.ExtraLarge),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Column {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = track.displayArtist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            TrackInfoContent(track = track)
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        },
    )
}

/** Содержимое информации о треке: используется в диалоге и на экране плеера. */
@Composable
fun TrackInfoContent(
    track: Track,
    modifier: Modifier = Modifier,
) {
    var probe by remember(track.id, track.playbackUri) { mutableStateOf<StreamProbe?>(null) }
    var loading by remember(track.id, track.playbackUri) { mutableStateOf(true) }
    var failed by remember(track.id, track.playbackUri) { mutableStateOf(false) }
    val container = LocalApp.current
    val context = LocalContext.current
    val downloadRow by remember(container, track.id) {
        container?.downloads?.observeTrack(track.id) ?: flowOf(null)
    }.collectAsStateWithLifecycle(initialValue = null)
    val playerState by remember(container) {
        container?.player?.state ?: flowOf(com.expressive.music.playback.PlayerUiState())
    }.collectAsStateWithLifecycle(initialValue = com.expressive.music.playback.PlayerUiState())
    val activeFormat = playerState.audioFormat?.takeIf { it.trackId == track.id }

    LaunchedEffect(track.id, track.playbackUri, activeFormat) {
        if (probe == null) {
            loading = true
        }
        failed = false
        val result = runCatching {
            StreamInspector.inspect(context, track, activeFormat)
        }.getOrNull()
        probe = result
        failed = result == null
        loading = false
    }

    Column(modifier = modifier) {
        InfoRow("Источник", track.sourceName)
        InfoRow("ID источника", track.sourceId)
        InfoRow("Альбом", track.displayAlbum)
        InfoRow("Длительность", if (track.isLive) "Эфир" else formatDuration(track.durationMs))
        if (!track.year.isNullOrBlank()) InfoRow("Год", track.year)

        DividerThin(modifier = Modifier.padding(vertical = 10.dp))

        if (loading) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Определяем качество потока…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            InfoRow("Провайдер потока", probe?.provider ?: track.sourceName)
            InfoRow("Качество", probe?.qualityLine() ?: if (failed) "недоступно" else "неизвестно")
            probe?.note?.let { InfoRow("Примечание", it) }
            if (probe?.preview == true || track.isPreview) {
                val previewNote = when (track.sourceId) {
                    "yandex" -> "Полная версия доступна после входа в Яндекс Музыку с активным Яндекс Плюсом."
                    "soundcloud" -> "Полная версия доступна только с подпиской SoundCloud Go+."
                    else -> "Доступна только предварительная версия трека."
                }
                Text(
                    text = previewNote,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }

        DividerThin(modifier = Modifier.padding(vertical = 10.dp))
        InfoRow("Загрузка", downloadStatusLine(downloadRow))
        if (downloadRow?.status == DownloadEntity.STATUS_DONE) {
            InfoRow("Файл", downloadLocation(downloadRow))
        }
        if (downloadRow?.status == DownloadEntity.STATUS_RUNNING) {
            LinearProgressIndicator(
                progress = { (downloadRow?.progress ?: 0).coerceIn(0, 100) / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        }

        InfoRow(
            label = "Поток",
            value = track.playbackUri.take(96) + if (track.playbackUri.length > 96) "…" else "",
            monospace = true,
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String, monospace: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(132.dp),
        )
        Text(
            text = value,
            style = if (monospace) {
                MaterialTheme.typography.labelSmall
            } else {
                MaterialTheme.typography.bodyMedium
            },
            fontWeight = if (monospace) FontWeight.Normal else FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun downloadMenuLabel(row: DownloadEntity?): String = when (row?.status) {
    DownloadEntity.STATUS_QUEUED -> "В очереди на загрузку"
    DownloadEntity.STATUS_RUNNING -> "Скачивается… ${row.progress.coerceIn(0, 100)}%"
    DownloadEntity.STATUS_DONE -> "Скачано"
    DownloadEntity.STATUS_FAILED -> "Повторить загрузку"
    else -> "Скачать"
}

private fun downloadStatusLine(row: DownloadEntity?): String = when (row?.status) {
    DownloadEntity.STATUS_QUEUED -> "В очереди"
    DownloadEntity.STATUS_RUNNING -> "Скачивается… ${row.progress.coerceIn(0, 100)}%"
    DownloadEntity.STATUS_DONE -> "Скачано"
    DownloadEntity.STATUS_FAILED -> "Ошибка: ${row.error ?: "неизвестно"}"
    else -> "Не скачано"
}

private fun downloadLocation(row: DownloadEntity?): String {
    val uri = row?.localUri.orEmpty()
    if (uri.startsWith("file://")) {
        val path = uri.removePrefix("file://")
        val marker = "/Expressive/"
        val tail = path.substringAfter(marker, path.substringAfterLast('/'))
        return "Music/Expressive/$tail"
    }
    return "Music/Expressive"
}

private fun StreamProbe.qualityLine(): String {
    val parts = buildList {
        val tag = qualityTag?.takeIf { it.isNotBlank() }
        val codecName = codec?.takeIf { it.isNotBlank() }
        if (tag != null && !tag.equals(codecName, ignoreCase = true)) add(tag)
        codecName?.let { add(it) }
        bitrateKbps?.takeIf { it > 0 }?.let { add("$it kbps") }
        sampleRateHz?.takeIf { it > 0 }?.let {
            add(String.format(Locale.US, "%.1f kHz", it / 1000f))
        }
        bitDepth?.takeIf { it > 0 }?.let { add("$it bit") }
        if (preview) add("30 сек")
        if (hifiAvailable) {
            if (tag.equals("Lossless", ignoreCase = true)) add("HiFi")
            else add("HiFi доступен")
        }
    }
    return parts.joinToString(" · ").ifBlank { "не удалось определить" }
}

/** Выбор плейлиста: список + быстрое создание (M3 ExtraLarge dialog). */
@Composable
fun PlaylistPickerDialog(
    playlists: List<Playlist>,
    onPick: (Long) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(ExpressiveCorners.ExtraLarge),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(
                text = "Добавить в плейлист",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column {
                if (playlists.isEmpty()) {
                    Text(
                        text = "Плейлистов пока нет — создайте новый:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }
                playlists.forEach { playlist ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(ExpressiveCorners.Medium))
                            .clickable { onPick(playlist.id) }
                            .padding(horizontal = 10.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(ExpressiveCorners.Small))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(playlist.name, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${playlist.trackCount} трек(ов)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Название плейлиста") },
                    singleLine = true,
                    shape = RoundedCornerShape(ExpressiveCorners.Medium),
                )
            }
        },
        confirmButton = {
            if (name.isNotBlank()) {
                Button(
                    onClick = { onCreate(name.trim()) },
                    shape = CircleShape,
                ) {
                    Text("Создать")
                }
            } else {
                TextButton(onClick = onDismiss) { Text("Закрыть") }
            }
        },
        dismissButton = {
            if (name.isNotBlank()) {
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        },
    )
}

/** Диалог подтверждения удаления. */
@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(ExpressiveCorners.ExtraLarge),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(); onDismiss() },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
            ) {
                Text("Удалить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

/**
 * Тональная карточка плейлиста в медиатеке.
 * Внешнее скругление 20dp + padding 10dp -> концентрическое внутреннее скругление обложки 10dp.
 */
@Composable
fun PlaylistCard(
    playlist: Playlist,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(ExpressiveCorners.LargeIncreased))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            url = playlist.artworkUri,
            size = 56.dp,
            cornerRadius = ExpressiveCorners.concentric(ExpressiveCorners.LargeIncreased, 10.dp),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${playlist.trackCount} трек(ов)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onLongClick) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Удалить плейлист",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Тональная плашка-подсказка. */
@Composable
fun HintBar(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ExpressiveCorners.Large))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Default.Favorite,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Выбор конкретного варианта загрузки. Для видео сначала предлагается
 * «Аудио или видео», затем реальные кодеки/битрейты или разрешения.
 */
@Composable
fun DownloadQualityDialog(
    prompt: DownloadPrompt,
    onDismiss: () -> Unit,
    onConfirm: (DownloadOption, Boolean) -> Unit,
) {
    val track = prompt.track
    val options = prompt.options
    val videoAvailable = options.hasVideo
    var kind by remember(track.id) {
        mutableStateOf(
            if (videoAvailable && prompt.initialOption?.isVideo == true) {
                DownloadKind.VIDEO
            } else {
                DownloadKind.AUDIO
            },
        )
    }
    var selectedId by remember(track.id, kind) {
        mutableStateOf(
            if (kind == DownloadKind.VIDEO) {
                prompt.initialOption?.takeIf { it.isVideo }?.id ?: options.defaultVideo()?.id
            } else {
                prompt.initialOption?.takeUnless { it.isVideo }?.id
                    ?: options.defaultAudio(StreamQuality.HIGH)?.id
            },
        )
    }
    var rememberChoice by remember(track.id) { mutableStateOf(false) }

    val visibleOptions = if (kind == DownloadKind.VIDEO) options.video else options.audio
    val selected = visibleOptions.firstOrNull { it.id == selectedId }
        ?: visibleOptions.firstOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(ExpressiveCorners.ExtraLarge),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Column {
                Text(
                    text = if (videoAvailable) "Что скачать?" else "Качество загрузки",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                if (videoAvailable) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        DownloadModeCard(
                            title = "Аудио",
                            subtitle = "Только звук",
                            icon = Icons.Default.GraphicEq,
                            selected = kind == DownloadKind.AUDIO,
                            onClick = { kind = DownloadKind.AUDIO },
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        DownloadModeCard(
                            title = "Видео",
                            subtitle = "Со звуком",
                            icon = Icons.Default.OndemandVideo,
                            selected = kind == DownloadKind.VIDEO,
                            onClick = { kind = DownloadKind.VIDEO },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = if (kind == DownloadKind.VIDEO) {
                            "Доступные разрешения"
                        } else {
                            "Доступные аудиоформаты"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }

                if (visibleOptions.isEmpty()) {
                    Text(
                        text = "Источник не сообщил доступные варианты. Будет скачано лучшее качество.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    visibleOptions.forEach { option ->
                        DownloadOptionRow(
                            option = option,
                            selected = selected?.id == option.id,
                            onClick = { selectedId = option.id },
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .clip(RoundedCornerShape(ExpressiveCorners.Large))
                        .clickable { rememberChoice = !rememberChoice }
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Запомнить вариант",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Для этого источника. Видео всё равно спросим отдельно",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = rememberChoice, onCheckedChange = { rememberChoice = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { selected?.let { onConfirm(it, rememberChoice) } },
                enabled = selected != null,
                shape = CircleShape,
            ) {
                Icon(
                    imageVector = if (kind == DownloadKind.VIDEO) {
                        Icons.Default.OndemandVideo
                    } else {
                        Icons.Default.Download
                    },
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (kind == DownloadKind.VIDEO) "Скачать видео" else "Скачать")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
private fun DownloadModeCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val content = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(ExpressiveCorners.Large))
            .background(container)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) content else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = content,
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) content.copy(alpha = 0.72f)
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DownloadOptionRow(
    option: DownloadOption,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val container = if (selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val content = if (selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ExpressiveCorners.Large))
            .background(container)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (option.isVideo) {
                Icons.Default.OndemandVideo
            } else {
                Icons.Default.GraphicEq
            },
            contentDescription = null,
            tint = if (selected) content else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = option.label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = content,
            )
            Text(
                text = option.hint,
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) {
                    content.copy(alpha = 0.75f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Выбрано",
                tint = content,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
