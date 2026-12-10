package com.expressive.music.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.Track
import com.expressive.music.data.source.SearchDiagnostics
import com.expressive.music.ui.LocalApp
import com.expressive.music.ui.components.Artwork
import com.expressive.music.ui.components.Chip
import com.expressive.music.ui.components.ConnectedButtonGroup
import com.expressive.music.ui.components.ConnectedGroupItem
import com.expressive.music.ui.components.DownloadIconButton
import com.expressive.music.ui.components.EmptyState
import com.expressive.music.ui.components.ExpressivePullToRefresh
import com.expressive.music.ui.components.PlaylistPickerDialog
import com.expressive.music.ui.components.SectionHeader
import com.expressive.music.ui.components.TrackActionsMenu
import com.expressive.music.ui.components.TrackRow
import com.expressive.music.ui.settings.DownloadQueueDialog
import com.expressive.music.ui.theme.ExpressiveCorners
import com.expressive.music.util.looksLikeUrl
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    onPlayAll: (List<Track>, Int) -> Unit,
    onAlbumClick: (Album) -> Unit = {},
    onArtistClick: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: SearchViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle(initialValue = emptyList())
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
    val container = LocalApp.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val playerState by (container?.player?.state ?: flowOf(com.expressive.music.playback.PlayerUiState()))
        .collectAsStateWithLifecycle(initialValue = com.expressive.music.playback.PlayerUiState())
    val downloadRows by remember(container) {
        container?.downloads?.observe() ?: flowOf(emptyList())
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val disabledSources by remember(container) {
        container?.preferences?.disabledSources ?: flowOf(emptySet())
    }.collectAsStateWithLifecycle(initialValue = emptySet())
    var pickedTrack by remember { mutableStateOf<Track?>(null) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var showDownloadQueue by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.loadFavorites() }

    val sourceItems = buildList {
        add(ConnectedGroupItem(id = "all", label = "Мультипоиск"))
        add(ConnectedGroupItem(id = "video", label = "Видео"))
        viewModel.sources()
            .filterNot { it.id in disabledSources }
            .forEach { source ->
                val label = if (source.id.startsWith("eclipse:")) "Eclipse · ${source.title}" else source.title
                add(ConnectedGroupItem(id = source.id, label = label))
            }
    }

    ExpressivePullToRefresh(
        isRefreshing = state.loading,
        onRefresh = viewModel::refresh,
        modifier = modifier.fillMaxSize(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
        // Editorial screen header + журнал поиска для диагностики источников.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 20.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Поиск",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Box {
                IconButton(onClick = { showDownloadQueue = true }) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = "Очередь загрузок",
                        tint = if (downloadRows.any {
                                it.status == com.expressive.music.data.db.DownloadEntity.STATUS_RUNNING ||
                                    it.status == com.expressive.music.data.db.DownloadEntity.STATUS_QUEUED
                            }
                        ) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                val active = downloadRows.count {
                    it.status == com.expressive.music.data.db.DownloadEntity.STATUS_RUNNING ||
                        it.status == com.expressive.music.data.db.DownloadEntity.STATUS_QUEUED
                }
                if (active > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 4.dp, end = 2.dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = active.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            }
            if (diagnostics.isNotEmpty()) {
                IconButton(onClick = { showDiagnostics = true }) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "Диагностика поиска",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                IconButton(onClick = { showDiagnostics = true }) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "Диагностика поиска",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // M3 Expressive Pill Search Bar (corner-full, tonal surfaceContainerHigh, no harsh border)
        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            placeholder = {
                Text(
                    text = "Поиск...",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            leadingIcon = {
                IconButton(
                    onClick = {
                        keyboard?.hide()
                        viewModel.submitSearch()
                    },
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Найти",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { viewModel.onQueryChange("") }) {
                        Icon(
                            imageVector = Icons.Default.Clear,
                            contentDescription = "Очистить",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            singleLine = true,
            shape = CircleShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    keyboard?.hide()
                    viewModel.submitSearch()
                },
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Connected Button Group for source filters
        ConnectedButtonGroup(
            items = sourceItems,
            selectedId = state.sourceFilter ?: "all",
            onSelect = { id -> viewModel.setSourceFilter(if (id == "all") null else id) },
            scrollable = true,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        Spacer(modifier = Modifier.height(10.dp))

        when {
            state.loading -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = if (state.isUrlMode) "Разбираем ссылку…" else "Ищем в источниках…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            state.error != null -> {
                EmptyState(
                    icon = Icons.Default.WifiOff,
                    title = "Не получилось",
                    subtitle = state.error,
                    modifier = Modifier.padding(top = 24.dp),
                )
            }

            state.groups.isEmpty() && state.query.isBlank() && history.isNotEmpty() -> {
                SectionHeader(
                    title = "Недавние запросы",
                    actionLabel = "Очистить",
                    onAction = { viewModel.clearHistory() },
                )
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    items(history, key = { it }) { query ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(ExpressiveCorners.Large))
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .clickable { viewModel.useHistoryItem(query) }
                                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = query,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { viewModel.useHistoryItem(query) }) {
                                Icon(
                                    imageVector = Icons.Default.NorthWest,
                                    contentDescription = "Повторить",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            state.groups.isEmpty() && state.albums.isEmpty() && state.artists.isEmpty() -> {
                if (looksLikeUrl(state.query)) {
                    EmptyState(
                        icon = Icons.Default.Link,
                        title = "Ссылка не дала результатов",
                        subtitle = "Попробуйте прямой адрес файла, страницу с плеером или .m3u/.m3u8-плейлист",
                    )
                } else if (state.query.isBlank()) {
                    val quickTopics = listOf(
                        "Lo-Fi", "Synthwave", "Phonk", "Кино",
                        "Deep House", "Indie Rock", "Ambient", "Linkin Park",
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Text(
                            text = "Быстрый поиск",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            quickTopics.forEach { topic ->
                                Chip(
                                    label = topic,
                                    selected = false,
                                    onClick = { viewModel.useHistoryItem(topic) },
                                )
                            }
                        }
                    }
                } else {
                    EmptyState(
                        icon = Icons.Default.Search,
                        title = "Ничего не найдено",
                        subtitle = "Попробуйте другой запрос или вставьте ссылку на страницу с музыкой",
                    )
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    if (state.artists.isNotEmpty()) {
                        item(key = "artists") {
                            SectionHeader(title = "Исполнители")
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(state.artists, key = { it.name.lowercase() }) { artist ->
                                    SearchArtistCard(
                                        artist = artist,
                                        onClick = { onArtistClick(artist.name) },
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                    if (state.albums.isNotEmpty()) {
                        item(key = "albums") {
                            SectionHeader(title = "Альбомы")
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                items(state.albums, key = { it.key }) { album ->
                                    SearchAlbumCard(
                                        album = album,
                                        onClick = { onAlbumClick(album) },
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                    }
                    state.groups.forEachIndexed { groupIndex, group ->
                        item(key = "header:$groupIndex") {
                            SectionHeader(
                                title = group.sourceTitle + if (group.error != null) " · ошибка" else "",
                            )
                        }
                        if (group.error != null && group.tracks.isEmpty()) {
                            item(key = "error:$groupIndex") {
                                Text(
                                    text = "Источник не ответил: ${group.error}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                                )
                            }
                        }
                        itemsIndexed(
                            group.tracks,
                            key = { index, track -> "group$groupIndex-$index-${track.id}" },
                        ) { trackIndex, track ->
                            TrackRow(
                                track = track,
                                onClick = { onPlayAll(group.tracks, trackIndex) },
                                isCurrent = playerState.current?.id == track.id,
                                isPlaying = playerState.current?.id == track.id && playerState.isPlaying,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                                subtitle = if (track.album != null) "${track.displayArtist} · ${track.displayAlbum}"
                                else track.displayArtist,
                                trailing = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (favoriteIds.contains(track.id)) {
                                            Icon(
                                                imageVector = Icons.Default.Favorite,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                        }
                                        if (!track.isLocal) {
                                            DownloadIconButton(
                                                track = track,
                                                onDownload = { viewModel.download(track) },
                                            )
                                        }
                                        TrackActionsMenu(
                                            track = track,
                                            onPlayNext = { viewModel.playNext(track) },
                                            onAddToQueue = { viewModel.addToQueue(track) },
                                            onDownload = if (track.isLocal) null else ({ viewModel.download(track) }),
                                            onToggleFavorite = { viewModel.toggleFavorite(track) },
                                            onAddToPlaylist = { pickedTrack = track },
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
        }
    }

    if (showDownloadQueue) {
        DownloadQueueDialog(
            downloads = downloadRows,
            onDismiss = { showDownloadQueue = false },
            onRetry = { trackId -> scope.launch { container?.downloads?.retry(trackId) } },
            onCancel = { trackId ->
                scope.launch { container?.downloads?.cancel(trackId) }
            },
            onRemove = { trackId -> scope.launch { container?.downloads?.remove(trackId) } },
            onRetryAll = { scope.launch { container?.downloads?.retryAllFailed() } },
            onCancelAll = { scope.launch { container?.downloads?.cancelAll() } },
        )
    }

    if (showDiagnostics) {
        SearchDiagnosticsDialog(
            entries = diagnostics,
            onDismiss = { showDiagnostics = false },
        )
    }

    pickedTrack?.let { track ->
        PlaylistPickerDialog(
            playlists = playlists,
            onPick = { playlistId ->
                viewModel.addToPlaylist(playlistId, track)
                pickedTrack = null
            },
            onCreate = { name ->
                viewModel.createPlaylistAndAdd(name, track)
                pickedTrack = null
            },
            onDismiss = { pickedTrack = null },
        )
    }
}


@Composable
private fun SearchAlbumCard(album: Album, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(148.dp)
            .clip(RoundedCornerShape(ExpressiveCorners.Large))
            .clickable(onClick = onClick)
            .padding(4.dp),
    ) {
        Artwork(
            url = album.artworkUri,
            size = 140.dp,
            cornerRadius = ExpressiveCorners.Large,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = album.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        Text(
            text = album.artist.ifBlank { album.sourceName },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}


@Composable
private fun SearchArtistCard(artist: Artist, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(104.dp)
            .clip(RoundedCornerShape(ExpressiveCorners.Large))
            .clickable(onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Artwork(
            url = artist.artworkUri,
            size = 92.dp,
            cornerRadius = 46.dp,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = artist.name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = artist.sourceName.ifBlank { "Исполнитель" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SearchDiagnosticsDialog(
    entries: List<SearchDiagnostics.Entry>,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Диагностика поиска") },
        text = {
            if (entries.isEmpty()) {
                Text(
                    "Пока пусто. Выполните поиск — здесь появятся этапы, ошибки и время ответа каждого источника.\n\n" +
                        "Для разработчика те же строки пишутся в Logcat с тегом ${SearchDiagnostics.TAG}.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 460.dp)) {
                    items(entries.asReversed()) { entry ->
                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                            Text(
                                text = "${entry.sourceTitle} · ${entry.stage}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            val color = when (entry.status) {
                                "ok" -> MaterialTheme.colorScheme.primary
                                "empty" -> MaterialTheme.colorScheme.onSurfaceVariant
                                else -> MaterialTheme.colorScheme.error
                            }
                            Text(
                                text = "${entry.status.uppercase()} · ${entry.resultCount} рез. · ${entry.elapsedMs} мс",
                                style = MaterialTheme.typography.labelSmall,
                                color = color,
                            )
                            entry.message?.takeIf { it.isNotBlank() }?.let { message ->
                                Text(
                                    text = message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 5,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                if (entries.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            val report = buildString {
                                appendLine("ExpressiveMusic search diagnostics")
                                entries.asReversed().forEach { entry ->
                                    appendLine(
                                        "${entry.sourceTitle} [${entry.stage}] ${entry.status} " +
                                            "count=${entry.resultCount} ${entry.elapsedMs}ms" +
                                            entry.message?.let { " — $it" }.orEmpty(),
                                    )
                                }
                            }
                            clipboard.setText(AnnotatedString(report))
                        },
                    ) { Text("Скопировать") }
                }
                TextButton(onClick = onDismiss) { Text("Закрыть") }
            }
        },
    )
}
