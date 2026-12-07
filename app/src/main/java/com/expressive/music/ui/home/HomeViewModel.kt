package com.expressive.music.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.expressive.music.MusicApp
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HomeState(
    val loading: Boolean = true,
    val lastPlayed: Track? = null,
    val recent: List<Track> = emptyList(),
    val favorites: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val radio: List<Track> = emptyList(),
    val hasLocalMusic: Boolean = false,
    val error: String? = null,
)

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as MusicApp).container

    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val lastPlayed = container.preferences.lastPlayedOnce()
                    val recent = container.library.recent(16)
                    val favorites = container.library.favorites().first().take(16)
                    val albums = container.library.albums().take(16)
                    val radio = container.radioSource.top(8)
                    val localCount = container.localSource.all(1).size
                    HomeState(
                        loading = false,
                        lastPlayed = lastPlayed,
                        recent = container.library.enrich(recent),
                        favorites = favorites,
                        albums = albums,
                        radio = radio,
                        hasLocalMusic = localCount > 0,
                    )
                }
            }
            _state.value = result.getOrElse {
                HomeState(loading = false, error = it.message ?: "Не удалось загрузить данные")
            }
        }
    }

    fun play(tracks: List<Track>, index: Int = 0, shuffle: Boolean = false) {
        if (tracks.isEmpty()) return
        container.player.playAll(tracks, index, shuffle)
    }
}
