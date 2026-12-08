package com.expressive.music.data.source

import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.ApiServices
import com.expressive.music.data.net.garr
import com.expressive.music.data.net.glong
import com.expressive.music.data.net.gobj
import com.expressive.music.data.net.gobjects
import com.expressive.music.data.net.gstr
import com.google.gson.JsonObject

/**
 * Audius — открытый децентрализованный музыкальный каталог
 * с полными бесплатными MP3-потоками. REST — Retrofit2 + Gson.
 */
class AudiusSource : MusicSource {

    override val id: String = "audius"
    override val title: String = "Audius"

    private val base = "https://discoveryprovider.audius.co"

    override suspend fun search(query: String, limit: Int): List<Track> {
        if (query.isBlank()) return emptyList()
        val root = runCatching { ApiServices.audius.searchTracks(query) }.getOrNull()
            ?: return emptyList()
        return root.garr("data")?.gobjects().orEmpty()
            .take(limit)
            .mapNotNull(::parseTrack)
    }

    override suspend fun searchAlbums(query: String, limit: Int): List<Album> {
        if (query.isBlank()) return emptyList()
        val root = runCatching { ApiServices.audius.searchPlaylists(query) }.getOrNull()
            ?: return emptyList()
        return root.garr("data")?.gobjects().orEmpty().take(limit).mapNotNull { item ->
            val playlistId = item.gstr("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = (item.gstr("playlist_name") ?: item.gstr("name"))
                ?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val user = item.gobj("user")
            Album(
                key = "audius|$playlistId",
                title = title,
                artist = user?.gstr("name").orEmpty().ifBlank { "Audius" },
                artworkUri = artworkUrl(item),
                trackCount = item.glong("track_count")?.toInt() ?: 0,
                year = item.gstr("release_date")?.take(4)?.toIntOrNull(),
                sourceId = id,
                sourceName = this.title,
            )
        }
    }

    override suspend fun albumTracks(albumKey: String): List<Track> {
        val playlistId = albumKey.substringAfter('|', albumKey).trim()
        if (playlistId.isBlank()) return emptyList()
        val root = runCatching { ApiServices.audius.playlistTracks(playlistId) }.getOrNull()
            ?: return emptyList()
        return root.garr("data")?.gobjects().orEmpty()
            .mapNotNull { parseTrack(it, fallbackAlbumKey = "audius|$playlistId") }
    }

    private fun parseTrack(
        item: JsonObject,
        fallbackAlbumKey: String? = null,
    ): Track? {
        val trackId = item.gstr("id")?.takeIf { it.isNotBlank() } ?: return null
        val title = item.gstr("title")?.takeIf { it.isNotBlank() } ?: return null
        val user = item.gobj("user")
        val artist = user?.gstr("name").orEmpty()
        val durationMs = item.glong("duration")?.times(1000L)
        val albumRef = item.gobj("album_backlink")

        return Track(
            id = "audius:$trackId",
            title = title,
            artist = artist,
            album = item.gstr("album_name"),
            albumKey = fallbackAlbumKey,
            durationMs = durationMs,
            artworkUri = artworkUrl(item),
            playbackUri = "$base/v1/tracks/$trackId/stream?app_name=ExpressiveMusic",
            sourceId = id,
            sourceName = this.title,
            trackNumber = item.glong("track_num")?.toInt(),
            year = albumRef?.gstr("release_date")?.take(4)
                ?: item.gstr("release_date")?.take(4),
        )
    }

    private fun artworkUrl(item: JsonObject): String? {
        val artworkObj = item.gobj("artwork") ?: return null
        return artworkObj.gstr("1000x1000")
            ?: artworkObj.gstr("480x480")
            ?: artworkObj.gstr("150x150")
    }
}