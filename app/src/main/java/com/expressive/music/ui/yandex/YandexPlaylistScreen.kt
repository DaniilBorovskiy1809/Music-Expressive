package com.expressive.music.ui.yandex

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.expressive.music.data.model.Track
import com.expressive.music.data.source.YandexRemotePlaylist
import com.expressive.music.playback.PlayerUiState
import com.expressive.music.ui.LocalApp
import com.expressive.music.ui.components.EmptyState
import com.expressive.music.ui.components.ExpressivePullToRefresh
import com.expressive.music.ui.components.TrackActionsMenu
import com.expressive.music.ui.components.TrackRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun YandexPlaylistScreen(
    uid: Long,
    kind: Int,
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = LocalApp.current ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshToken by remember { mutableStateOf(0) }
    val playerState by container.player.state.collectAsStateWithLifecycle(initialValue = PlayerUiState())

    val playlist = remember(uid, kind, title) {
        YandexRemotePlaylist(uid = uid, kind = kind, title = title, trackCount = 0)
    }
    val isLiked = kind < 0

    LaunchedEffect(uid, kind, refreshToken) {
        loading = tracks.isEmpty()
        error = null
        val result = runCatching {
            withContext(Dispatchers.IO) {
                if (isLiked) container.yandexPlaylists.likedTracks()
                else container.yandexPlaylists.tracks(playlist)
            }
        }
        tracks = result.getOrDefault(emptyList())
        error = result.exceptionOrNull()?.message
        loading = false
    }

    ExpressivePullToRefresh(
        isRefreshing = loading,
        onRefresh = { refreshToken++ },
        modifier = modifier.fillMaxSize(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 12.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Black,
                )
                Text(
                    text = if (isLiked) {
                        "Любимые треки · Яндекс Музыка · ${tracks.size}"
                    } else {
                        "Плейлист Яндекс Музыки · ${tracks.size} трек(ов)"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { refreshToken++ }) { Text("Обновить") }
        }

        when {
            loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            error != null -> EmptyState(
                icon = Icons.Default.MusicNote,
                title = "Не удалось загрузить плейлист",
                subtitle = error ?: "Ошибка Яндекса",
            )
            tracks.isEmpty() -> EmptyState(
                icon = Icons.Default.MusicNote,
                title = "В плейлисте пока нет треков",
                subtitle = "Добавьте трек через меню «Добавить в плейлист Яндекса»",
            )
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                item {
                    TextButton(
                        onClick = { container.player.playAll(tracks, 0) },
                        modifier = Modifier.padding(horizontal = 12.dp),
                    ) {
                        Text("Слушать всё")
                    }
                }
                itemsIndexed(tracks, key = { index, track -> "track-$index-${track.id}" }) { index, track ->
                    TrackRow(
                        track = track,
                        onClick = { container.player.playAll(tracks, index) },
                        isCurrent = playerState.current?.id == track.id,
                        isPlaying = playerState.current?.id == track.id && playerState.isPlaying,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                        subtitle = track.displayArtist,
                        trailing = {
                            TrackActionsMenu(
                                track = track,
                                onPlayNext = { container.player.playNext(track) },
                                onAddToQueue = { container.player.addToQueue(track) },
                                onRemoveFromLibrary = null,
                                onDelete = if (isLiked) {
                                    null
                                } else {
                                    {
                                        scope.launch {
                                            val result = runCatching {
                                                withContext(Dispatchers.IO) {
                                                    container.yandexPlaylists.removeTrack(playlist, track)
                                                }
                                            }
                                            result.fold(
                                                onSuccess = { refreshToken++ },
                                                onFailure = {
                                                    Toast.makeText(
                                                        context,
                                                        it.message ?: "Не удалось удалить трек",
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                },
                                            )
                                        }
                                    }
                                },
                            )
                        },
                    )
                }
            }
        }
        }
    }
}