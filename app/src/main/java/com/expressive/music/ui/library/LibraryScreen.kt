package com.expressive.music.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expressive.music.data.db.DownloadEntity
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.Track
import com.expressive.music.ui.LocalApp
import com.expressive.music.ui.components.Artwork
import com.expressive.music.ui.components.ConfirmDialog
import com.expressive.music.ui.components.EmptyState
import com.expressive.music.ui.components.PlaylistCard
import com.expressive.music.ui.components.PlaylistPickerDialog
import com.expressive.music.ui.components.SectionHeader
import com.expressive.music.ui.components.TrackActionsMenu
import com.expressive.music.ui.components.TrackRow
import com.expressive.music.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun LibraryScreen(
    onAlbumClick: (Album) -> Unit,
    onPlaylistClick: (Long) -> Unit,
    onNeedPermission: () -> Unit,
    initialTab: LibraryTab = LibraryTab.TRACKS,
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = viewModel(),
) {
    val container = LocalApp.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val favoriteIds by viewModel.favoritesFlow().collectAsStateWithLifecycle(initialValue = emptySet())

    var pickedTrack by remember { mutableStateOf<Track?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(initialTab) { viewModel.setTab(initialTab) }

    Column(modifier = modifier.fillMaxSize()) {
        androidx.compose.material3.ScrollableTabRow(
            selectedTabIndex = state.tab.ordinal,
            modifier = Modifier.fillMaxWidth(),
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.primary,
            edgePadding = 16.dp,
            divider = {},
        ) {
            LibraryTab.entries.forEach { tab ->
                Tab(
                    selected = state.tab == tab,
                    onClick = { viewModel.setTab(tab) },
                    text = { Text(tab.title, style = MaterialTheme.typography.labelMedium) },
                )
            }
        }

        when {
            state.permissionNeeded -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.LibraryMusic,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(48.dp),
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "Нужен доступ к музыке на устройстве",
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Чтобы видеть локальные треки и альбомы, разрешите чтение аудио. "
                            + "Всё остальное — поиск, веб-парсер, радио — работает и без этого.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Button(onClick = onNeedPermission) { Text("Дать доступ") }
                }
            }

            state.loading -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }

            else -> {
                when (state.tab) {
                    LibraryTab.TRACKS -> TracksTab(
                        tracks = state.tracks,
                        favoriteIds = favoriteIds,
                        onPlay = { index -> viewModel.play(state.tracks, index) },
                        onPlayNext = { track -> viewModel.addToQueue(track) },
                        onQueue = { track -> viewModel.addToQueue(track) },
                        onDownload = { track -> viewModel.download(track) },
                        onFavorite = { track -> viewModel.toggleFavorite(track) },
                        onPickPlaylist = { track -> pickedTrack = track },
                    )

                    LibraryTab.ALBUMS -> {
                        if (state.albums.isEmpty()) {
                            EmptyState(
                                icon = Icons.Default.Album,
                                title = "Альбомов пока нет",
                                subtitle = "Они появятся после сканирования музыки на устройстве",
                            )
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                contentPadding = PaddingValues(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                items(state.albums, key = { it.key }) { album ->
                                    AlbumGridCard(album = album, onClick = { onAlbumClick(album) })
                                }
                            }
                        }
                    }

                    LibraryTab.ARTISTS -> {
                        if (state.artists.isEmpty()) {
                            EmptyState(icon = Icons.Default.Person, title = "Исполнителей пока нет")
                        } else {
                            LazyColumn(modifier = Modifier.fillMaxSize()) {
                                items(state.artists, key = { it.name }) { artist ->
                                    ArtistRow(
                                        artist = artist,
                                        onClick = {
                                            val tracks = state.tracksOf(artist)
                                            viewModel.play(tracks, 0)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    LibraryTab.PLAYLISTS -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            SectionHeader(
                                title = "Плейлисты",
                                actionLabel = "Новый",
                                onAction = { showCreateDialog = true },
                            )
                            if (state.playlists.isEmpty()) {
                                EmptyState(
                                    icon = Icons.Default.MusicNote,
                                    title = "Плейлистов пока нет",
                                    subtitle = "Соберите свои подборки из любого источника",
                                )
                            } else {
                                LazyColumn(modifier = Modifier.fillMaxSize()) {
                                    items(state.playlists, key = { "pl-${it.id}" }) { playlist ->
                                        PlaylistCard(
                                            playlist = playlist,
                                            onClick = { onPlaylistClick(playlist.id) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    LibraryTab.DOWNLOADS -> {
                        DownloadsTab(
                            downloads = state.downloads,
                            onOpen = { entity ->
                                scope.launch {
                                    container?.library?.savedTrack(entity.trackId)?.let { track ->
                                        viewModel.play(listOf(track))
                                    }
                                }
                            },
                            onCancel = { viewModel.cancelDownload(it) },
                            onDelete = { viewModel.removeDownload(it) },
                        )
                    }
                }
            }
        }
    }

    pickedTrack?.let { track ->
        PlaylistPickerDialog(
            playlists = state.playlists,
            onPick = { playlistId ->
                scope.launch { container?.library?.addToPlaylist(playlistId, track) }
                pickedTrack = null
            },
            onCreate = { name ->
                viewModel.createPlaylist(name) { playlistId ->
                    scope.launch { container?.library?.addToPlaylist(playlistId, track) }
                }
                pickedTrack = null
            },
            onDismiss = { pickedTrack = null },
        )
    }

    if (showCreateDialog) {
        CreatePlaylistDialog(
            onCreate = { name ->
                viewModel.createPlaylist(name) { id -> onPlaylistClick(id) }
                showCreateDialog = false
            },
            onDismiss = { showCreateDialog = false },
        )
    }
}

@Composable
private fun TracksTab(
    tracks: List<Track>,
    favoriteIds: Set<String>,
    onPlay: (Int) -> Unit,
    onPlayNext: (Track) -> Unit,
    onQueue: (Track) -> Unit,
    onDownload: (Track) -> Unit,
    onFavorite: (Track) -> Unit,
    onPickPlaylist: (Track) -> Unit,
) {
    if (tracks.isEmpty()) {
        EmptyState(
            icon = Icons.Default.Search,
            title = "Треков пока нет",
            subtitle = "Найдите музыку во вкладке «Поиск» — она попадёт сюда",
        )
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        itemsIndexed(tracks) { index, track ->
            TrackRow(
                track = track,
                onClick = { onPlay(index) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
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
                        TrackActionsMenu(
                            track = track,
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onQueue(track) },
                            onDownload = if (track.isLocal) null else ({ onDownload(track) }),
                            onToggleFavorite = { onFavorite(track) },
                            onAddToPlaylist = { onPickPlaylist(track) },
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun AlbumGridCard(album: Album, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Artwork(url = album.artworkUri, size = 160.dp, cornerRadius = 10.dp)
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = album.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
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

@Composable
private fun ArtistRow(artist: Artist, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(url = artist.artworkUri, size = 48.dp, cornerRadius = 24.dp)
        Spacer(modifier = Modifier.width(14.dp))
        Column {
            Text(artist.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = "${artist.trackCount} трек(ов)",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        }
    }
}

@Composable
private fun DownloadsTab(
    downloads: List<DownloadEntity>,
    onOpen: (DownloadEntity) -> Unit,
    onCancel: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    if (downloads.isEmpty()) {
        EmptyState(
            icon = Icons.Default.Download,
            title = "Скачанного нет",
            subtitle = "Нажмите «Скачать» в меню любого трека — он будет доступен офлайн",
        )
        return
    }
    var pendingDelete by remember { mutableStateOf<String?>(null) }

    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(downloads, key = { it.trackId }) { item ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = item.status == DownloadEntity.STATUS_DONE) { onOpen(item) }
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = statusLabel(item),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (item.status == DownloadEntity.STATUS_FAILED) MaterialTheme.colorScheme.error
                            else TextSecondary,
                            maxLines = 1,
                        )
                    }
                    if (item.status == DownloadEntity.STATUS_DONE) {
                        Icon(
                            imageVector = Icons.Default.FolderSpecial,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    TextButton(onClick = { pendingDelete = item.trackId }) {
                        Text("Удалить", color = TextSecondary, style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (item.status == DownloadEntity.STATUS_RUNNING || item.status == DownloadEntity.STATUS_QUEUED) {
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { item.progress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }
            }
        }
    }

    pendingDelete?.let { trackId ->
        ConfirmDialog(
            title = "Удалить загрузку?",
            message = "Файл будет удалён из медиатеки устройства",
            onConfirm = { onDelete(trackId) },
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun statusLabel(item: DownloadEntity): String = when (item.status) {
    DownloadEntity.STATUS_DONE -> "Скачано · ${item.artist}"
    DownloadEntity.STATUS_FAILED -> "Ошибка: ${item.error ?: "неизвестно"}"
    DownloadEntity.STATUS_RUNNING -> "Загрузка… ${item.progress}%"
    else -> "В очереди…"
}

@Composable
private fun CreatePlaylistDialog(onCreate: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        title = { Text("Новый плейлист") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Название") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
            )
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                onClick = { if (name.isNotBlank()) onCreate(name.trim()) },
            ) { Text("Создать") }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}
