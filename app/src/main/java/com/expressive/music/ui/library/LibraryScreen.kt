package com.expressive.music.ui.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.expressive.music.data.db.DownloadEntity
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.Track
import com.expressive.music.data.source.YandexRemotePlaylist
import com.expressive.music.ui.LocalApp
import com.expressive.music.ui.components.Artwork
import com.expressive.music.ui.components.ConfirmDialog
import com.expressive.music.ui.components.ConnectedButtonGroup
import com.expressive.music.ui.components.ConnectedGroupItem
import com.expressive.music.ui.components.EmptyState
import com.expressive.music.ui.components.ExpressivePullToRefresh
import com.expressive.music.ui.components.PlaylistCard
import com.expressive.music.ui.components.PlaylistPickerDialog
import com.expressive.music.ui.components.SectionHeader
import com.expressive.music.ui.components.TrackActionsMenu
import com.expressive.music.ui.components.TrackRow
import com.expressive.music.ui.components.WavyProgressIndicator
import com.expressive.music.ui.theme.ExpressiveCorners
import com.expressive.music.util.FileShare
import com.expressive.music.util.ShareableAudio
import kotlinx.coroutines.launch

@Composable
fun LibraryScreen(
    onAlbumClick: (Album) -> Unit,
    onArtistClick: (Artist) -> Unit,
    onPlaylistClick: (Long) -> Unit,
    onYandexPlaylistClick: (YandexRemotePlaylist) -> Unit,
    onYandexLikesClick: () -> Unit,
    onNeedPermission: () -> Unit,
    initialTab: LibraryTab = LibraryTab.TRACKS,
    initialFavorites: Boolean = false,
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = viewModel(),
) {
    val container = LocalApp.current
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val favoriteIds by viewModel.favoritesFlow().collectAsStateWithLifecycle(initialValue = emptySet())
    val downloadsById = remember(state.downloads) { state.downloads.associateBy { it.trackId } }

    var pickedTrack by remember { mutableStateOf<Track?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var pendingDeletePlaylistId by remember { mutableStateOf<Long?>(null) }
    var pendingRemoveTrack by remember { mutableStateOf<Track?>(null) }
    var showCreateYandexDialog by remember { mutableStateOf(false) }
    var pendingDeleteYandex by remember { mutableStateOf<YandexRemotePlaylist?>(null) }
    var pendingRenameYandex by remember { mutableStateOf<YandexRemotePlaylist?>(null) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedTrackIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(initialTab) { viewModel.setTab(initialTab) }
    LaunchedEffect(state.tab) {
        if (state.tab != LibraryTab.TRACKS && state.tab != LibraryTab.DOWNLOADS) {
            selectionMode = false
            selectedTrackIds = emptySet()
        }
    }

    val shareableTracksMap = remember(state.tracks, downloadsById) {
        state.tracks.mapNotNull { t ->
            val uri = FileShare.localUriFor(t, downloadsById[t.id]) ?: return@mapNotNull null
            t.id to ShareableAudio(t.title, t.displayArtist, uri)
        }.toMap()
    }
    val shareableDownloadsMap = remember(state.downloads) {
        state.downloads.mapNotNull { dl ->
            if (dl.status != DownloadEntity.STATUS_DONE || dl.localUri.isNullOrBlank()) return@mapNotNull null
            dl.trackId to ShareableAudio(dl.title, dl.artist, dl.localUri)
        }.toMap()
    }
    val currentShareableMap = if (state.tab == LibraryTab.DOWNLOADS) shareableDownloadsMap else shareableTracksMap

    val tabItems = remember {
        LibraryTab.entries.map { ConnectedGroupItem(id = it.name, label = it.title) }
    }

    ExpressivePullToRefresh(
        isRefreshing = state.refreshing,
        onRefresh = viewModel::pullRefresh,
        modifier = modifier.fillMaxSize(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
        // Editorial header + отправка локальных/скачанных файлов
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 20.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (selectionMode) "Выбрано: ${selectedTrackIds.size}" else "Медиатека",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (selectionMode) {
                IconButton(
                    onClick = {
                        selectedTrackIds = if (selectedTrackIds.size == currentShareableMap.size) {
                            emptySet()
                        } else {
                            currentShareableMap.keys
                        }
                    },
                ) {
                    Icon(
                        imageVector = Icons.Default.SelectAll,
                        contentDescription = "Выбрать все",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(
                    enabled = selectedTrackIds.isNotEmpty(),
                    onClick = {
                        val entries = selectedTrackIds.mapNotNull { currentShareableMap[it] }
                        selectionMode = false
                        selectedTrackIds = emptySet()
                        scope.launch { FileShare.shareTracks(context, entries) }
                    },
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Отправить выбранные",
                        tint = if (selectedTrackIds.isNotEmpty()) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                IconButton(
                    onClick = {
                        selectionMode = false
                        selectedTrackIds = emptySet()
                    },
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Отмена",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if ((state.tab == LibraryTab.TRACKS || state.tab == LibraryTab.DOWNLOADS) &&
                currentShareableMap.isNotEmpty()
            ) {
                IconButton(
                    onClick = {
                        selectionMode = true
                        selectedTrackIds = emptySet()
                    },
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Отправить файлы",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // Official M3 Expressive Connected Button Group replacing legacy ScrollableTabRow
        ConnectedButtonGroup(
            items = tabItems,
            selectedId = state.tab.name,
            onSelect = { name ->
                LibraryTab.entries.firstOrNull { it.name == name }?.let(viewModel::setTab)
            },
            scrollable = true,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        Spacer(modifier = Modifier.height(10.dp))

        when {
            state.permissionNeeded && state.tab in setOf(
                LibraryTab.TRACKS,
                LibraryTab.ALBUMS,
                LibraryTab.ARTISTS,
            ) -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.LibraryMusic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "Нужен доступ к музыке на устройстве",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Чтобы видеть локальные треки и альбомы, разрешите чтение аудио. " +
                                "Всё остальное — поиск, веб-парсер, радио — работает и без этого.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        Button(
                            onClick = onNeedPermission,
                            shape = CircleShape,
                        ) {
                            Text("Дать доступ")
                        }
                    }
                }
            }

            state.loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            }

            else -> {
                when (state.tab) {
                    LibraryTab.TRACKS -> TracksTab(
                        tracks = state.tracks,
                        favoriteIds = favoriteIds,
                        initialFavorites = initialFavorites,
                        selectionMode = selectionMode,
                        selectedIds = selectedTrackIds,
                        shareableIds = shareableTracksMap.keys,
                        onToggleSelect = { trackId ->
                            if (trackId in shareableTracksMap) {
                                selectedTrackIds = if (trackId in selectedTrackIds) {
                                    selectedTrackIds - trackId
                                } else {
                                    selectedTrackIds + trackId
                                }
                            }
                        },
                        onEnterSelection = { trackId ->
                            if (trackId in shareableTracksMap) {
                                selectionMode = true
                                selectedTrackIds = setOf(trackId)
                            }
                        },
                        onPlay = { index -> viewModel.play(state.tracks, index) },
                        onPlayNext = { track -> viewModel.playNext(track) },
                        onQueue = { track -> viewModel.addToQueue(track) },
                        onDownload = { track -> viewModel.download(track) },
                        onFavorite = { track -> viewModel.toggleFavorite(track) },
                        onPickPlaylist = { track -> pickedTrack = track },
                        onRemoveFromLibrary = { track -> pendingRemoveTrack = track },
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
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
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
                            EmptyState(
                                icon = Icons.Default.Person,
                                title = "Исполнителей пока нет",
                                subtitle = "Добавляйте треки в избранное, плейлисты или скачивайте — карточки артистов появятся здесь",
                            )
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                items(state.artists, key = { it.name }) { artist ->
                                    ArtistGridCard(
                                        artist = artist,
                                        onClick = { onArtistClick(artist) },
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
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(bottom = 24.dp),
                                ) {
                                    items(state.playlists, key = { "pl-${it.id}" }) { playlist ->
                                        PlaylistCard(
                                            playlist = playlist,
                                            onClick = { onPlaylistClick(playlist.id) },
                                            onLongClick = { pendingDeletePlaylistId = playlist.id },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    LibraryTab.DOWNLOADS -> {
                        DownloadsTab(
                            downloads = state.downloads,
                            selectionMode = selectionMode,
                            selectedIds = selectedTrackIds,
                            onToggleSelect = { trackId ->
                                if (trackId in shareableDownloadsMap) {
                                    selectedTrackIds = if (trackId in selectedTrackIds) {
                                        selectedTrackIds - trackId
                                    } else {
                                        selectedTrackIds + trackId
                                    }
                                }
                            },
                            onEnterSelection = { trackId ->
                                if (trackId in shareableDownloadsMap) {
                                    selectionMode = true
                                    selectedTrackIds = setOf(trackId)
                                }
                            },
                            onShareOne = { entity ->
                                val uri = entity.localUri ?: return@DownloadsTab
                                scope.launch {
                                    FileShare.shareTracks(
                                        context,
                                        listOf(ShareableAudio(entity.title, entity.artist, uri)),
                                    )
                                }
                            },
                            onOpen = { entity ->
                                scope.launch {
                                    val saved = container?.library?.savedTrack(entity.trackId)
                                    val localPlayable = container?.library
                                        ?.isLocalUriPlayable(entity.localUri) == true
                                    val track = when {
                                        saved != null && localPlayable ->
                                            saved.copy(playbackUri = entity.localUri.orEmpty(), isLocal = true)
                                        saved != null -> saved
                                        localPlayable -> Track(
                                            id = entity.trackId,
                                            title = entity.title,
                                            artist = entity.artist,
                                            album = entity.album,
                                            artworkUri = entity.artworkUri,
                                            playbackUri = entity.localUri.orEmpty(),
                                            sourceId = "downloads",
                                            sourceName = "Загрузки",
                                            isLocal = true,
                                        )
                                        else -> null
                                    }
                                    if (track != null) viewModel.play(listOf(track))
                                }
                            },
                            onCancel = { viewModel.cancelDownload(it) },
                            onDelete = { viewModel.removeDownload(it) },
                        )
                    }

                    LibraryTab.YANDEX -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            SectionHeader(
                                title = "Плейлисты Яндекса",
                                actionLabel = if (viewModel.isYandexConnected()) "Новый" else null,
                                onAction = if (viewModel.isYandexConnected()) {
                                    { showCreateYandexDialog = true }
                                } else {
                                    null
                                },
                            )
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextButton(onClick = { viewModel.refreshYandexPlaylists() }) {
                                    Text("Обновить")
                                }
                                if (!viewModel.isYandexConnected()) {
                                    Text(
                                        text = "Войдите в Яндекс Музыку в настройках",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (viewModel.isYandexConnected()) {
                                YandexLikedCard(onClick = onYandexLikesClick)
                            }
                            when {
                                state.yandexLoading -> Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator()
                                }
                                state.yandexError != null -> EmptyState(
                                    icon = Icons.Default.MusicNote,
                                    title = "Не удалось загрузить",
                                    subtitle = state.yandexError ?: "Ошибка Яндекса",
                                )
                                state.yandexPlaylists.isEmpty() -> EmptyState(
                                    icon = Icons.Default.MusicNote,
                                    title = "Плейлистов Яндекса пока нет",
                                    subtitle = "Создайте отдельный плейлист — он не смешивается с локальными",
                                )
                                else -> LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(bottom = 24.dp),
                                ) {
                                    items(state.yandexPlaylists, key = { "ya-${it.key}" }) { playlist ->
                                        YandexPlaylistCard(
                                            playlist = playlist,
                                            onClick = { onYandexPlaylistClick(playlist) },
                                            onLongClick = { pendingDeleteYandex = playlist },
                                            onRename = { pendingRenameYandex = playlist },
                                        )
                                    }
                                }
                            }
                        }
                    }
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

    pendingDeletePlaylistId?.let { id ->
        ConfirmDialog(
            title = "Удалить плейлист?",
            message = "Треки останутся в вашей медиатеке",
            onConfirm = { viewModel.deletePlaylist(id) },
            onDismiss = { pendingDeletePlaylistId = null },
        )
    }

    pendingRemoveTrack?.let { track ->
        ConfirmDialog(
            title = "Убрать трек из медиатеки?",
            message = "Трек также исчезнет из избранного и локальных плейлистов. " +
                "Скачанный файл будет удалён, если он есть.",
            onConfirm = {
                viewModel.removeFromLibrary(track)
                pendingRemoveTrack = null
            },
            onDismiss = { pendingRemoveTrack = null },
        )
    }

    if (showCreateYandexDialog) {
        YandexNameDialog(
            title = "Новый плейлист Яндекса",
            initial = "",
            confirmLabel = "Создать",
            onConfirm = { name ->
                viewModel.createYandexPlaylist(name) { created ->
                    showCreateYandexDialog = false
                    onYandexPlaylistClick(created)
                }
            },
            onDismiss = { showCreateYandexDialog = false },
        )
    }

    pendingRenameYandex?.let { playlist ->
        YandexNameDialog(
            title = "Переименовать плейлист",
            initial = playlist.title,
            confirmLabel = "Сохранить",
            onConfirm = { name ->
                viewModel.renameYandexPlaylist(playlist, name)
                pendingRenameYandex = null
            },
            onDismiss = { pendingRenameYandex = null },
        )
    }

    pendingDeleteYandex?.let { playlist ->
        ConfirmDialog(
            title = "Удалить плейлист Яндекса?",
            message = "«${playlist.title}» будет удалён из аккаунта Яндекс Музыки.",
            onConfirm = {
                viewModel.deleteYandexPlaylist(playlist)
                pendingDeleteYandex = null
            },
            onDismiss = { pendingDeleteYandex = null },
        )
    }
}

@Composable
private fun TracksTab(
    tracks: List<Track>,
    favoriteIds: Set<String>,
    initialFavorites: Boolean,
    selectionMode: Boolean,
    selectedIds: Set<String>,
    shareableIds: Set<String>,
    onToggleSelect: (String) -> Unit,
    onEnterSelection: (String) -> Unit,
    onPlay: (Int) -> Unit,
    onPlayNext: (Track) -> Unit,
    onQueue: (Track) -> Unit,
    onDownload: (Track) -> Unit,
    onFavorite: (Track) -> Unit,
    onPickPlaylist: (Track) -> Unit,
    onRemoveFromLibrary: (Track) -> Unit,
) {
    var onlyFavorites by remember(initialFavorites) { mutableStateOf(initialFavorites) }
    val shown = if (onlyFavorites) tracks.filter { it.id in favoriteIds } else tracks
    val container = LocalApp.current
    val playerState by (container?.player?.state ?: kotlinx.coroutines.flow.flowOf(
        com.expressive.music.playback.PlayerUiState(),
    )).collectAsStateWithLifecycle(initialValue = com.expressive.music.playback.PlayerUiState())

    Column(modifier = Modifier.fillMaxSize()) {
        if (tracks.isNotEmpty() && favoriteIds.isNotEmpty()) {
            ConnectedButtonGroup(
                items = listOf(
                    ConnectedGroupItem("all", "Все (${tracks.size})"),
                    ConnectedGroupItem("fav", "Любимые (${tracks.count { it.id in favoriteIds }})"),
                ),
                selectedId = if (onlyFavorites) "fav" else "all",
                onSelect = { onlyFavorites = it == "fav" },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Spacer(modifier = Modifier.height(6.dp))
        }

        if (shown.isEmpty()) {
            EmptyState(
                icon = if (onlyFavorites) Icons.Default.Favorite else Icons.Default.Search,
                title = if (onlyFavorites) "Любимых треков пока нет" else "Треков пока нет",
                subtitle = if (onlyFavorites) "Нажимайте сердечко в плеере или поиске"
                else "Найдите музыку во вкладке «Поиск» — она попадёт сюда",
            )
            return
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            itemsIndexed(shown) { _, track ->
                val originalIndex = tracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                val canShare = track.id in shareableIds
                val isSelected = selectionMode && track.id in selectedIds
                TrackRow(
                    track = track,
                    onClick = {
                        if (selectionMode) {
                            if (canShare) onToggleSelect(track.id)
                        } else {
                            onPlay(originalIndex)
                        }
                    },
                    onLongClick = if (canShare && !selectionMode) {
                        { onEnterSelection(track.id) }
                    } else null,
                    isCurrent = playerState.current?.id == track.id,
                    isPlaying = playerState.current?.id == track.id && playerState.isPlaying,
                    isSelected = isSelected,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                    subtitle = if (track.album != null) "${track.displayArtist} · ${track.displayAlbum}"
                    else track.displayArtist,
                    trailing = {
                        if (selectionMode) {
                            if (canShare) {
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = { onToggleSelect(track.id) },
                                )
                            }
                        } else {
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
                                    onRemoveFromLibrary = if (
                                        track.id.startsWith("local:") ||
                                        track.id.startsWith("folder:")
                                    ) {
                                        null
                                    } else {
                                        { onRemoveFromLibrary(track) }
                                    },
                                )
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun AlbumGridCard(album: Album, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ExpressiveCorners.LargeIncreased))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(8.dp),
    ) {
        val innerCorner = ExpressiveCorners.concentric(ExpressiveCorners.LargeIncreased, 8.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(innerCorner))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (album.artworkUri.isNullOrBlank()) {
                Icon(
                    imageVector = Icons.Default.Album,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(44.dp),
                )
            } else {
                AsyncImage(
                    model = album.artworkUri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = album.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Text(
            text = album.artist,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun ArtistGridCard(artist: Artist, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(ExpressiveCorners.LargeIncreased))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (artist.artworkUri.isNullOrBlank()) {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(40.dp),
                )
            } else {
                AsyncImage(
                    model = artist.artworkUri,
                    contentDescription = artist.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = artist.name,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "${artist.trackCount} трек(ов)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadsTab(
    downloads: List<DownloadEntity>,
    selectionMode: Boolean,
    selectedIds: Set<String>,
    onToggleSelect: (String) -> Unit,
    onEnterSelection: (String) -> Unit,
    onShareOne: (DownloadEntity) -> Unit,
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(downloads, key = { it.trackId }) { item ->
            val isDone = item.status == DownloadEntity.STATUS_DONE && !item.localUri.isNullOrBlank()
            val isSelected = selectionMode && item.trackId in selectedIds
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(ExpressiveCorners.LargeIncreased))
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.surfaceContainer,
                    )
                    .combinedClickable(
                        enabled = if (selectionMode) isDone else item.status == DownloadEntity.STATUS_DONE,
                        onClick = {
                            if (selectionMode) {
                                if (isDone) onToggleSelect(item.trackId)
                            } else {
                                onOpen(item)
                            }
                        },
                        onLongClick = if (isDone && !selectionMode) {
                            { onEnterSelection(item.trackId) }
                        } else null,
                    )
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = statusLabel(item),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (item.status == DownloadEntity.STATUS_FAILED) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                        )
                    }
                    if (selectionMode) {
                        if (isDone) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { onToggleSelect(item.trackId) },
                            )
                        }
                    } else {
                        if (isDone) {
                            IconButton(onClick = { onShareOne(item) }) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = "Отправить файл",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.FolderSpecial,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        TextButton(onClick = { pendingDelete = item.trackId }) {
                            Text(
                                text = "Удалить",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
                if (item.status == DownloadEntity.STATUS_RUNNING || item.status == DownloadEntity.STATUS_QUEUED) {
                    Spacer(modifier = Modifier.height(8.dp))
                    WavyProgressIndicator(
                        progress = item.progress / 100f,
                        isAnimating = item.status == DownloadEntity.STATUS_RUNNING,
                        activeColor = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    )
                }
            }
        }
    }

    pendingDelete?.let { trackId ->
        ConfirmDialog(
            title = "Удалить загрузку?",
            message = "Файл будет удалён с устройства. Если трек не сохранён в избранном или плейлистах, он исчезнет из медиатеки.",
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
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(ExpressiveCorners.ExtraLarge),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(
                text = "Новый плейлист",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Название") },
                singleLine = true,
                shape = RoundedCornerShape(ExpressiveCorners.Medium),
            )
        },
        confirmButton = {
            Button(
                onClick = { if (name.isNotBlank()) onCreate(name.trim()) },
                shape = CircleShape,
            ) {
                Text("Создать")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
private fun YandexLikedCard(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(ExpressiveCorners.LargeIncreased))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(RoundedCornerShape(ExpressiveCorners.Medium))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Favorite,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Любимые",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Треки с отметкой «Мне нравится» в Яндекс Музыке",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun YandexPlaylistCard(
    playlist: YandexRemotePlaylist,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRename: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(ExpressiveCorners.LargeIncreased))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(RoundedCornerShape(ExpressiveCorners.Medium))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (playlist.artworkUri.isNullOrBlank()) {
                Icon(
                    imageVector = Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            } else {
                AsyncImage(
                    model = playlist.artworkUri,
                    contentDescription = playlist.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${playlist.trackCount} трек(ов) · Яндекс",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onRename) { Text("Имя") }
        TextButton(onClick = onLongClick) {
            Text("Удалить", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun YandexNameDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(initial) { mutableStateOf(initial) }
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
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Название") },
                singleLine = true,
                shape = RoundedCornerShape(ExpressiveCorners.Medium),
            )
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank(),
                onClick = { onConfirm(name.trim()) },
                shape = CircleShape,
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}
