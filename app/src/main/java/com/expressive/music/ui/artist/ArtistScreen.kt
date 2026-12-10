package com.expressive.music.ui.artist

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Person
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Track
import com.expressive.music.ui.LocalApp
import com.expressive.music.ui.components.DownloadIconButton
import com.expressive.music.ui.components.Artwork
import com.expressive.music.ui.components.EmptyState
import com.expressive.music.ui.components.ExpressivePullToRefresh
import com.expressive.music.ui.components.PlaylistPickerDialog
import com.expressive.music.ui.components.SectionHeader
import com.expressive.music.ui.components.TrackActionsMenu
import com.expressive.music.ui.components.TrackRow
import com.expressive.music.ui.theme.ExpressiveCorners
import com.expressive.music.ui.theme.ExpressiveMotion
import com.expressive.music.ui.theme.rememberArtworkGradient
import kotlinx.coroutines.flow.flowOf

@Composable
fun ArtistScreen(
    artistName: String,
    artistKey: String = "",
    onBack: () -> Unit,
    onAlbumClick: (Album) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ArtistViewModel = viewModel(),
) {
    LaunchedEffect(artistName, artistKey) { viewModel.load(artistName, artistKey) }

    val state by viewModel.state.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle(initialValue = emptySet())
    val container = LocalApp.current
    val playerState by (container?.player?.state ?: flowOf(com.expressive.music.playback.PlayerUiState()))
        .collectAsStateWithLifecycle(initialValue = com.expressive.music.playback.PlayerUiState())
    var pickedTrack by remember { mutableStateOf<Track?>(null) }

    val artworkGradient = rememberArtworkGradient(state.artworkUri)
    val glowPrimary by animateColorAsState(
        targetValue = artworkGradient.primary,
        animationSpec = ExpressiveMotion.slowEffects(),
        label = "artistGlow",
    )

    ExpressivePullToRefresh(
        isRefreshing = state.loadingLibrary || state.loadingOnline,
        onRefresh = { viewModel.refresh(state.artistName.ifBlank { artistName }, artistKey) },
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
                text = "Исполнитель",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            // Hero Artist Card
            item {
                ArtistHeroCard(
                    artistName = state.artistName.ifBlank { artistName },
                    artworkUri = state.artworkUri,
                    glowColor = glowPrimary,
                    libraryCount = state.libraryTracks.size,
                    albumCount = state.albums.size,
                    onlineCount = state.onlineTracks.size,
                    canPlay = state.allPlayableTracks.isNotEmpty(),
                    onPlay = { viewModel.playAll(state.allPlayableTracks, 0) },
                    onShuffle = { viewModel.playAll(state.allPlayableTracks, 0, shuffle = true) },
                )
            }

            // Artist's Albums
            if (state.albums.isNotEmpty()) {
                item {
                    SectionHeader(title = "Альбомы")
                }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(state.albums, key = { it.key }) { album ->
                            ArtistAlbumCard(album = album, onClick = { onAlbumClick(album) })
                        }
                    }
                }
            }

            // Library tracks of this artist
            if (state.libraryTracks.isNotEmpty()) {
                item {
                    SectionHeader(title = "В вашей медиатеке")
                }
                itemsIndexed(state.libraryTracks, key = { idx, t -> "lib-$idx-${t.id}" }) { index, track ->
                    TrackRow(
                        track = track,
                        onClick = { viewModel.playAll(state.libraryTracks, index) },
                        isCurrent = playerState.current?.id == track.id,
                        isPlaying = playerState.current?.id == track.id && playerState.isPlaying,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                        subtitle = track.album ?: track.sourceName,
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

            // Online popular tracks of this artist
            if (!state.offlineMode) {
                item {
                    SectionHeader(title = "Популярное онлайн")
                }
                if (state.loadingOnline) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 2.5.dp,
                            )
                        }
                    }
                } else if (state.onlineTracks.isNotEmpty()) {
                    itemsIndexed(state.onlineTracks, key = { idx, t -> "online-$idx-${t.id}" }) { index, track ->
                        TrackRow(
                            track = track,
                            onClick = { viewModel.playAll(state.onlineTracks, index) },
                            isCurrent = playerState.current?.id == track.id,
                            isPlaying = playerState.current?.id == track.id && playerState.isPlaying,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                            subtitle = if (track.album != null) "${track.displayAlbum} · ${track.sourceName}"
                            else track.sourceName,
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    DownloadIconButton(
                                        track = track,
                                        onDownload = { viewModel.download(track) },
                                    )
                                    TrackActionsMenu(
                                        track = track,
                                        onPlayNext = { viewModel.addToQueue(track) },
                                        onAddToQueue = { viewModel.addToQueue(track) },
                                        onDownload = { viewModel.download(track) },
                                        onToggleFavorite = { viewModel.toggleFavorite(track) },
                                        onAddToPlaylist = { pickedTrack = track },
                                    )
                                }
                            },
                        )
                    }
                } else if (state.libraryTracks.isEmpty() && !state.loadingLibrary) {
                    item {
                        EmptyState(
                            icon = Icons.Default.Person,
                            title = "Треки не найдены",
                            subtitle = "Попробуйте найти треки этого исполнителя во вкладке «Поиск»",
                        )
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
private fun ArtistHeroCard(
    artistName: String,
    artworkUri: String?,
    glowColor: Color,
    libraryCount: Int,
    albumCount: Int,
    onlineCount: Int,
    canPlay: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(ExpressiveCorners.ExtraLarge))
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val r = size.width * 0.72f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(glowColor.copy(alpha = 0.28f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.22f),
                    radius = r,
                ),
                radius = r,
                center = Offset(size.width * 0.5f, size.height * 0.22f),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(112.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (artworkUri.isNullOrBlank()) {
                    Icon(
                        imageVector = Icons.Default.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(52.dp),
                    )
                } else {
                    AsyncImage(
                        model = artworkUri,
                        contentDescription = artistName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = artistName,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            val metaParts = buildList {
                if (libraryCount > 0) add("$libraryCount в медиатеке")
                if (albumCount > 0) add("$albumCount альб.")
                if (onlineCount > 0) add("$onlineCount онлайн")
            }
            if (metaParts.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = metaParts.joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onPlay,
                    enabled = canPlay,
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Слушать", style = MaterialTheme.typography.labelLarge)
                }
                FilledTonalButton(
                    onClick = onShuffle,
                    enabled = canPlay,
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Перемешать", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun ArtistAlbumCard(album: Album, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(136.dp)
            .clip(RoundedCornerShape(ExpressiveCorners.LargeIncreased))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onClick)
            .padding(8.dp),
    ) {
        Artwork(
            url = album.artworkUri,
            size = 120.dp,
            cornerRadius = ExpressiveCorners.concentric(ExpressiveCorners.LargeIncreased, 8.dp),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = album.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        Text(
            text = "${album.trackCount} трек(ов)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}
