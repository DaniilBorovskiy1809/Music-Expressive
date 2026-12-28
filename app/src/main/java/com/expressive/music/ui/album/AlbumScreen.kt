package com.expressive.music.ui.album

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Track
import com.expressive.music.ui.LocalApp
import com.expressive.music.ui.components.Artwork
import com.expressive.music.ui.components.EmptyState
import com.expressive.music.ui.components.ExpressivePullToRefresh
import com.expressive.music.ui.components.PlaylistPickerDialog
import com.expressive.music.ui.components.TrackActionsMenu
import com.expressive.music.ui.components.TrackRow
import com.expressive.music.ui.theme.ExpressiveCorners
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@Composable
fun AlbumScreen(
    albumKey: String,
    onBack: () -> Unit,
    onArtistClick: (Album) -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: AlbumViewModel = viewModel(),
) {
    LaunchedEffect(albumKey) { viewModel.load(albumKey) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val container = LocalApp.current
    val playerState by (container?.player?.state ?: flowOf(com.expressive.music.playback.PlayerUiState()))
        .collectAsStateWithLifecycle(initialValue = com.expressive.music.playback.PlayerUiState())
    val scope = rememberCoroutineScope()
    val playlists by remember(container) {
        container?.library?.playlists() ?: flowOf(emptyList())
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    var pickedTrack by remember { mutableStateOf<Track?>(null) }

    ExpressivePullToRefresh(
        isRefreshing = state.refreshing,
        onRefresh = { viewModel.load(albumKey, refresh = true) },
        modifier = modifier.fillMaxSize(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
            }
            Text(
                text = "Альбом",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        }

        if (state.loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
            return@Column
        }

        val album = state.album
        if (album == null) {
            EmptyState(
                icon = Icons.Default.PlayArrow,
                title = "Альбом не найден",
                subtitle = "Возможно, файл был удалён с устройства",
            )
            return@Column
        }

        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                AlbumHeader(
                    album = album,
                    trackCount = state.tracks.size,
                    onPlay = { viewModel.play(0) },
                    onShuffle = { viewModel.play(0, shuffle = true) },
                    onArtistClick = {
                        if (album.artist.isNotBlank() && album.artist != "—") {
                            onArtistClick(album)
                        }
                    },
                )
            }
            itemsIndexed(state.tracks, key = { index, track -> "track-$index-${track.id}" }) { index, track ->
                TrackRow(
                    track = track,
                    onClick = { viewModel.play(index) },
                    index = index,
                    isCurrent = playerState.current?.id == track.id,
                    isPlaying = playerState.current?.id == track.id && playerState.isPlaying,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                    trailing = {
                        TrackActionsMenu(
                            track = track,
                            onPlayNext = { container?.player?.playNext(track) },
                            onAddToQueue = { container?.player?.addToQueue(track) },
                            onDownload = if (track.isLocal) {
                                null
                            } else {
                                ({ scope.launch { container?.downloads?.request(track) } })
                            },
                            onToggleFavorite = {
                                scope.launch { container?.library?.toggleFavorite(track) }
                            },
                            onAddToPlaylist = { pickedTrack = track },
                        )
                    },
                )
            }
        }
        }
    }

    pickedTrack?.let { track ->
        PlaylistPickerDialog(
            playlists = playlists,
            onPick = { playlistId ->
                scope.launch { container?.library?.addToPlaylist(playlistId, track) }
                pickedTrack = null
            },
            onCreate = { name ->
                scope.launch {
                    val playlistId = container?.library?.createPlaylist(name)
                    if (playlistId != null) {
                        container?.library?.addToPlaylist(playlistId, track)
                    }
                }
                pickedTrack = null
            },
            onDismiss = { pickedTrack = null },
        )
    }
}

@Composable
private fun AlbumHeader(
    album: Album,
    trackCount: Int,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onArtistClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Artwork(
            url = album.artworkUri,
            size = 200.dp,
            cornerRadius = ExpressiveCorners.Large,
        )
        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = album.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = album.artist,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onArtistClick)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
        val meta = listOfNotNull(
            if (trackCount > 0) "$trackCount трек(ов)" else null,
            album.year?.toString(),
        ).joinToString(" · ")
        if (meta.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = meta,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onPlay,
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Слушать", style = MaterialTheme.typography.labelLarge)
            }
            FilledTonalButton(
                onClick = onShuffle,
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Shuffle,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Перемешать", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
