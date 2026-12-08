package com.expressive.music.data.source

import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Track

/**
 * Полноценный поиск и воспроизведение всех треков с SoundCloud через NewPipeExtractor.
 */
class SoundCloudSource : MusicSource {

    override val id: String = "soundcloud"
    override val title: String = "SoundCloud"

    override suspend fun search(query: String, limit: Int): List<Track> =
        NewPipeBridge.searchSoundCloud(query, limit)

    override suspend fun searchAlbums(query: String, limit: Int): List<Album> =
        NewPipeBridge.searchAlbums(id, query, limit)

    override suspend fun albumTracks(albumKey: String): List<Track> {
        val url = albumKey.substringAfter('|', "").trim()
        if (url.isBlank()) return emptyList()
        return NewPipeBridge.playlistTracks(id, url)
    }

    override suspend fun resolveUrl(url: String): List<Track> {
        if (!url.contains("soundcloud.com/", ignoreCase = true)) return emptyList()
        val resolved = NewPipeBridge.resolvePlayableUrl(NewPipeBridge.PREFIX_SOUNDCLOUD + url) ?: return emptyList()
        return listOf(
            Track(
                id = "sc:${url.hashCode().toUInt()}",
                title = url.substringAfterLast('/').replace('-', ' ').ifBlank { "SoundCloud трек" },
                artist = "SoundCloud",
                playbackUri = resolved,
                sourceId = id,
                sourceName = title,
            ),
        )
    }
}
