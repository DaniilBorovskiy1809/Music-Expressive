package com.expressive.music.ui.search

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expressive.music.ui.components.Chip
import com.expressive.music.ui.components.EmptyState
import com.expressive.music.ui.components.SectionHeader
import com.expressive.music.ui.components.TrackActionsMenu
import com.expressive.music.ui.components.TrackRow
import com.expressive.music.ui.theme.TextSecondary
import com.expressive.music.util.looksLikeUrl

@Composable
fun SearchScreen(
    onPlayAll: (List<com.expressive.music.data.model.Track>, Int) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SearchViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { viewModel.loadFavorites() }

    Column(modifier = modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            placeholder = { Text("Треки, артисты, альбомы или ссылка") },
            leadingIcon = {
                Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary)
            },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { viewModel.onQueryChange("") }) {
                        Icon(Icons.Default.Clear, contentDescription = "Очистить")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Chip(label = "Все", selected = state.sourceFilter == null, onClick = { viewModel.setSourceFilter(null) })
            viewModel.sources().forEach { source ->
                Chip(
                    label = source.title,
                    selected = state.sourceFilter == source.id,
                    onClick = { viewModel.setSourceFilter(source.id) },
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        when {
            state.loading -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = if (state.isUrlMode) "Разбираем ссылку…" else "Ищем в источниках…",
                        color = TextSecondary,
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
                    title = "История запросов",
                    actionLabel = "Очистить",
                    onAction = { viewModel.clearHistory() },
                )
                LazyColumn {
                    items(history, key = { it }) { query ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.History, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = query,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(vertical = 4.dp),
                            )
                            IconButton(onClick = { viewModel.useHistoryItem(query) }) {
                                Icon(Icons.Default.Search, contentDescription = "Повторить", tint = TextSecondary)
                            }
                        }
                    }
                }
            }

            state.groups.isEmpty() -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (looksLikeUrl(state.query)) {
                        EmptyState(
                            icon = Icons.Default.Link,
                            title = "Ссылка не дала результатов",
                            subtitle = "Попробуйте прямой адрес файла, страницу с плеером или .m3u/.m3u8-плейлист",
                        )
                    } else {
                        EmptyState(
                            icon = Icons.Default.Search,
                            title = "Ничего не найдено",
                            subtitle = "Попробуйте другой запрос или вставьте ссылку на страницу с музыкой",
                        )
                    }
                }
            }

            else -> {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    state.groups.forEachIndexed { groupIndex, group ->
                        item(key = "header:$groupIndex") {
                            SectionHeader(
                                title = group.sourceTitle + if (group.error != null) " · ошибка" else "",
                            )
                        }
                        itemsIndexed(
                            group.tracks,
                            key = { index, track -> "group$groupIndex-$index-${track.id}" },
                        ) { trackIndex, track ->
                            TrackRow(
                                track = track,
                                onClick = { onPlayAll(group.tracks, trackIndex) },
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                subtitle = if (track.album != null) "${track.displayArtist} · ${track.displayAlbum}"
                                else track.displayArtist,
                                trailing = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (!track.isLocal) {
                                            IconButton(onClick = { viewModel.download(track) }) {
                                                Icon(
                                                    imageVector = Icons.Default.Download,
                                                    contentDescription = "Скачать",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            }
                                        }
                                        TrackActionsMenu(
                                            track = track,
                                            onPlayNext = { viewModel.addToQueue(track) },
                                            onAddToQueue = { viewModel.addToQueue(track) },
                                            onDownload = if (track.isLocal) null else ({ viewModel.download(track) }),
                                            onToggleFavorite = { viewModel.toggleFavorite(track) },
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
