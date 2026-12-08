package com.expressive.music.ui.components

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.music.data.model.Track
import com.expressive.music.data.source.YandexRemotePlaylist
import com.expressive.music.ui.LocalApp
import com.expressive.music.ui.theme.ExpressiveCorners
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Отдельный выбор плейлиста Яндекс Музыки. Не смешивается с локальным
 * PlaylistPickerDialog: это разные хранилища и разные сетевые вызовы.
 */
@Composable
fun YandexPlaylistPickerDialog(
    track: Track,
    onDismiss: () -> Unit,
) {
    val container = LocalApp.current ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var playlists by remember { mutableStateOf<List<YandexRemotePlaylist>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var newName by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val result = runCatching {
            withContext(Dispatchers.IO) { container.yandexPlaylists.playlists() }
        }
        playlists = result.getOrDefault(emptyList())
        error = result.exceptionOrNull()?.message
        loading = false
    }

    fun add(playlist: YandexRemotePlaylist) {
        if (busy) return
        busy = true
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    container.yandexPlaylists.addTrack(playlist, track)
                }
            }
            busy = false
            result.fold(
                onSuccess = {
                    Toast.makeText(context, "Добавлено в «${playlist.title}»", Toast.LENGTH_SHORT).show()
                    onDismiss()
                },
                onFailure = { failure ->
                    error = failure.message ?: "Не удалось добавить трек в Яндекс"
                },
            )
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        shape = RoundedCornerShape(ExpressiveCorners.ExtraLarge),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Column {
                Text(
                    text = "Плейлисты Яндекса",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column {
                if (loading) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.width(20.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Загружаем плейлисты…")
                    }
                } else if (playlists.isEmpty()) {
                    Text(
                        text = error ?: "У аккаунта пока нет плейлистов Яндекса",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (error != null) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(playlists, key = { it.key }) { playlist ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !busy) { add(playlist) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = playlist.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${playlist.trackCount} трек(ов)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (busy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.width(18.dp),
                                        strokeWidth = 2.dp,
                                    )
                                }
                            }
                        }
                    }
                }
                error?.takeIf { playlists.isNotEmpty() }?.let { message ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Новый плейлист Яндекса") },
                    singleLine = true,
                    shape = RoundedCornerShape(ExpressiveCorners.Medium),
                )
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    enabled = newName.isNotBlank() && !busy,
                    onClick = {
                        val name = newName.trim()
                        busy = true
                        scope.launch {
                            val created = runCatching {
                                withContext(Dispatchers.IO) {
                                    container.yandexPlaylists.create(name)
                                }
                            }.getOrNull()
                            busy = false
                            if (created != null) {
                                newName = ""
                                add(created)
                            } else {
                                error = "Не удалось создать плейлист Яндекса"
                            }
                        }
                    },
                    shape = RoundedCornerShape(ExpressiveCorners.Large),
                ) {
                    Text("Создать и добавить")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Закрыть") }
        },
    )
}