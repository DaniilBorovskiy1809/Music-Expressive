package com.expressive.music.ui.playlist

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expressive.music.data.model.Track
import com.expressive.music.ui.LocalApp
import com.expressive.music.ui.components.Artwork
import com.expressive.music.ui.components.ConfirmDialog
import com.expressive.music.ui.components.EmptyState
import com.expressive.music.ui.components.RoundPlayerButton
import com.expressive.music.ui.components.TrackActionsMenu
import com.expressive.music.ui.components.TrackRow
import com.expressive.music.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun PlaylistScreen(
    playlistId: Long,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlaylistViewModel = viewModel(),
) {
    LaunchedEffect(playlistId) { viewModel.load(playlistId) }
    val container = LocalApp.current
    val scope = rememberCoroutineScope()
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showDelete by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
            }
            Text(
                text = state.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            IconButton(onClick = { showRename = true }) {
                Icon(Icons.Default.Edit, contentDescription = "Переименовать", tint = TextSecondary)
            }
            IconButton(onClick = { showDelete = true }) {
                Icon(Icons.Default.Delete, contentDescription = "Удалить", tint = TextSecondary)
            }
        }

        if (state.loading) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
            return@Column
        }

        if (state.tracks.isEmpty()) {
            EmptyState(
                icon = Icons.Default.PlayArrow,
                title = "В плейлисте пока пусто",
                subtitle = "Добавляйте треки из любого источника через меню «⋮»",
            )
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Artwork(url = state.artworkUri, size = 96.dp, cornerRadius = 10.dp)
                        Spacer(modifier = Modifier.size(4.dp))
                        RoundPlayerButton(
                            onClick = { viewModel.play(0, shuffle = true) },
                            icon = Icons.Default.Shuffle,
                            contentDescription = "Перемешать",
                            size = 48.dp,
                            background = MaterialTheme.colorScheme.surfaceVariant,
                            tint = MaterialTheme.colorScheme.primary,
                            iconSize = 22.dp,
                        )
                        RoundPlayerButton(
                            onClick = { viewModel.play(0) },
                            icon = Icons.Default.PlayArrow,
                            contentDescription = "Слушать",
                            size = 56.dp,
                            iconSize = 28.dp,
                        )
                    }
                }
                itemsIndexed(state.tracks, key = { _, track -> track.id }) { index, track ->
                    TrackRow(
                        track = track,
                        onClick = { viewModel.play(index) },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        trailing = {
                            TrackActionsMenu(
                                track = track,
                                onPlayNext = { container?.player?.addToQueue(track) },
                                onAddToQueue = { container?.player?.addToQueue(track) },
                                onDownload = if (track.isLocal) null else {
                                    { scope.launch { container?.downloads?.enqueue(track) } }
                                },
                                onDelete = { viewModel.removeFromPlaylist(track) },
                            )
                        },
                    )
                }
                item {
                    TextButton(
                        onClick = { showDelete = true },
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Text("Удалить плейлист", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    if (showDelete) {
        ConfirmDialog(
            title = "Удалить плейлист?",
            message = "Треки останутся в библиотеке",
            onConfirm = { viewModel.deletePlaylist { onBack() } },
            onDismiss = { showDelete = false },
        )
    }

    if (showRename) {
        RenameDialog(
            initial = state.name,
            onConfirm = { name -> viewModel.rename(name); showRename = false },
            onDismiss = { showRename = false },
        )
    }
}

@Composable
private fun RenameDialog(initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        title = { Text("Переименовать плейлист") },
        text = {
            androidx.compose.material3.OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onConfirm(name.trim()) }) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}
