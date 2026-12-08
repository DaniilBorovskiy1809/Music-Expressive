package com.expressive.music.data.source

import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Audius — открытый децентрализованный музыкальный каталог с полными бесплатными MP3-потоками.
 */
class AudiusSource : MusicSource {

    override val id: String = "audius"
    override val title: String = "Audius"

    private val base = "https://discoveryprovider.audius.co"

    override suspend fun search(query: String, limit: Int): List<Track> {
        if (query.isBlank()) return emptyList()
        val url = "$base/v1/tracks/search".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("query", query)
            ?.addQueryParameter("app_name", "ExpressiveMusic")
            ?.build()
            ?.toString()
            ?: return emptyList()

        val body = runCatching { Http.bodyString(url) }.getOrNull() ?: return emptyList()
        val root = runCatching { Http.json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return emptyList()
        val data = root["data"] as? JsonArray ?: return emptyList()

        return data.filterIsInstance<JsonObject>().take(limit).mapNotNull(::parseTrack)
    }

    override suspend fun searchAlbums(query: String, limit: Int): List<Album> {
        if (query.isBlank()) return emptyList()
        val url = "$base/v1/playlists/search".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("query", query)
            ?.addQueryParameter("app_name", "ExpressiveMusic")
            ?.build()
            ?.toString()
            ?: return emptyList()

        val body = runCatching { Http.bodyString(url) }.getOrNull() ?: return emptyList()
        val root = runCatching { Http.json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: return emptyList()
        val data = root["data"] as? JsonArray ?: return emptyList()

        return data.filterIsInstance<JsonObject>().take(limit).mapNotNull { item ->
            val playlistId = item.str("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = (item.str("playlist_name") ?: item.str("name"))
                ?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val user = item["user"] as? JsonObject
            Album(
                key = "audius|$playlistId",
                title = title,
                artist = user?.str("name").orEmpty().ifBlank { "Audius" },
                artworkUri = artworkUrl(item),
                trackCount = item.longVal("track_count")?.toInt() ?: 0,
                year = item.str("release_date")?.take(4)?.toIntOrNull(),
                sourceId = id,
                sourceName = this.title,
            )
        }
    }

    override suspend fun albumTracks(albumKey: String): List<Track> {
        val playlistId = albumKey.substringAfter('|', albumKey).trim()
        if (playlistId.isBlank()) return emptyList()
        val url = "$base/v1/playlists/$playlistId/tracks".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("app_name", "ExpressiveMusic")
            ?.build()
            ?.toString()
            ?: return emptyList()

        val body = runCatching { Http.bodyString(url) }.getOrNull() ?: return emptyList()
        val root = runCatching { Http.json.parseToJsonElement(body) }.getOrNull() as? JsonObject
            ?: return emptyList()
        val data = root["data"] as? JsonArray ?: return emptyList()
        return data.filterIsInstance<JsonObject>()
            .mapNotNull { parseTrack(it, fallbackAlbumKey = "audius|$playlistId") }
    }

    private fun parseTrack(
        item: JsonObject,
        fallbackAlbumKey: String? = null,
    ): Track? {
        val trackId = item.str("id")?.takeIf { it.isNotBlank() } ?: return null
        val title = item.str("title")?.takeIf { it.isNotBlank() } ?: return null
        val user = item["user"] as? JsonObject
        val artist = user?.str("name").orEmpty()
        val durationMs = item.longVal("duration")?.times(1000L)
        val albumRef = item["album_backlink"] as? JsonObject

        return Track(
            id = "audius:$trackId",
            title = title,
            artist = artist,
            album = item.str("album_name"),
            albumKey = fallbackAlbumKey,
            durationMs = durationMs,
            artworkUri = artworkUrl(item),
            playbackUri = "$base/v1/tracks/$trackId/stream?app_name=ExpressiveMusic",
            sourceId = id,
            sourceName = this.title,
            trackNumber = item.longVal("track_num")?.toInt(),
            year = albumRef?.str("release_date")?.take(4)
                ?: item.str("release_date")?.take(4),
        )
    }

    private fun artworkUrl(item: JsonObject): String? {
        val artworkObj = item["artwork"] as? JsonObject ?: return null
        return artworkObj.str("1000x1000")
            ?: artworkObj.str("480x480")
            ?: artworkObj.str("150x150")
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.longVal(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull
}
