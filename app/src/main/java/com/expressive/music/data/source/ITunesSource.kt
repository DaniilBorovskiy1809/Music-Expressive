package com.expressive.music.data.source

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

        return response.results.mapNotNull { item ->
            val preview = item.str("previewUrl") ?: return@mapNotNull null
            val artwork = item.str("artworkUrl100")?.replace("100x100bb", "600x600bb")
            Track(
                id = "itunes:${item.long("trackId") ?: preview.hashCode()}",
                title = item.str("trackName") ?: return@mapNotNull null,
                artist = item.str("artistName").orEmpty(),
                album = item.str("collectionName"),
                albumKey = item.str("collectionName")?.let { name ->
                    "itunes|${name}|${item.str("artistName").orEmpty()}"
                },
                durationMs = item.long("trackTimeMillis")?.coerceAtMost(30_000) ?: 30_000,
                artworkUri = artwork,
                playbackUri = preview,
                sourceId = id,
                sourceName = title,
                trackNumber = item.str("trackNumber")?.toIntOrNull(),
                year = item.str("releaseDate")?.take(4),
            )
        }
    }
}
