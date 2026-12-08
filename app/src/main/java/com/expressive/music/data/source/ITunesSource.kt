package com.expressive.music.data.source

import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import com.expressive.music.util.long
import com.expressive.music.util.str
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Открытый поисковый индекс iTunes: метаданные всего каталога, обложки
 * и официальные 30-секундные превью для прослушивания.
 */
class ITunesSource : MusicSource {

    override val id: String = "itunes"
    override val title: String = "iTunes"

    @Serializable
    private data class SearchResponse(val results: List<JsonObject> = emptyList())

    override suspend fun search(query: String, limit: Int): List<Track> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val url = "https://itunes.apple.com/search".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("term", q)
            .addQueryParameter("media", "music")
            .addQueryParameter("entity", "song")
            .addQueryParameter("limit", limit.coerceIn(1, 50).toString())
            .build()
            .toString()

        val body = runCatching { Http.bodyString(url) }.getOrNull() ?: return emptyList()
        val response = runCatching { Http.json.decodeFromString<SearchResponse>(body) }.getOrNull() ?: return emptyList()

        return response.results.mapNotNull(::parseTrack)
    }

    override suspend fun searchAlbums(query: String, limit: Int): List<Album> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val url = "https://itunes.apple.com/search".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("term", q)
            .addQueryParameter("media", "music")
            .addQueryParameter("entity", "album")
            .addQueryParameter("limit", limit.coerceIn(1, 50).toString())
            .build()
            .toString()

        val body = runCatching { Http.bodyString(url) }.getOrNull() ?: return emptyList()
        val response = runCatching { Http.json.decodeFromString<SearchResponse>(body) }.getOrNull()
            ?: return emptyList()

        return response.results.mapNotNull { item ->
            val collectionId = item.long("collectionId") ?: return@mapNotNull null
            val title = item.str("collectionName")?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            Album(
                key = "itunes|$collectionId",
                title = title,
                artist = item.str("artistName").orEmpty(),
                artworkUri = item.str("artworkUrl100")?.replace("100x100bb", "600x600bb"),
                trackCount = item.long("trackCount")?.toInt() ?: 0,
                year = item.str("releaseDate")?.take(4)?.toIntOrNull(),
                sourceId = id,
                sourceName = this.title,
            )
        }
    }

    override suspend fun albumTracks(albumKey: String): List<Track> {
        val collectionId = albumKey.substringAfter('|', albumKey).trim()
        if (collectionId.isBlank()) return emptyList()
        val url = "https://itunes.apple.com/lookup".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("id", collectionId)
            .addQueryParameter("entity", "song")
            .addQueryParameter("limit", "200")
            .build()
            .toString()

        val body = runCatching { Http.bodyString(url) }.getOrNull() ?: return emptyList()
        val response = runCatching { Http.json.decodeFromString<SearchResponse>(body) }.getOrNull()
            ?: return emptyList()
        return response.results
            .filter { it.str("wrapperType") == "track" || it.str("kind") == "song" }
            .mapNotNull(::parseTrack)
            .sortedBy { it.trackNumber ?: Int.MAX_VALUE }
    }

    private fun parseTrack(item: JsonObject): Track? {
        val preview = item.str("previewUrl") ?: return null
        val artwork = item.str("artworkUrl100")?.replace("100x100bb", "600x600bb")
        val collectionId = item.long("collectionId")
        return Track(
            id = "itunes:${item.long("trackId") ?: preview.hashCode()}",
            title = item.str("trackName") ?: return null,
            artist = item.str("artistName").orEmpty(),
            album = item.str("collectionName"),
            albumKey = collectionId?.let { "itunes|$it" },
            durationMs = item.long("trackTimeMillis")?.coerceAtMost(30_000) ?: 30_000,
            artworkUri = artwork,
            playbackUri = preview,
            sourceId = id,
            sourceName = this.title,
            trackNumber = item.str("trackNumber")?.toIntOrNull(),
            year = item.str("releaseDate")?.take(4),
        )
    }
}
