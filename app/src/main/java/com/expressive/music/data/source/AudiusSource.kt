package com.expressive.music.data.source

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

        return data.filterIsInstance<JsonObject>().take(limit).mapNotNull { item ->
            val trackId = item.str("id")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = item.str("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val user = item["user"] as? JsonObject
            val artist = user?.str("name").orEmpty()
            val artworkObj = item["artwork"] as? JsonObject
            val artwork = artworkObj?.str("480x480") ?: artworkObj?.str("150x150")
            val durationMs = item.longVal("duration")?.times(1000L)

            Track(
                id = "audius:$trackId",
                title = title,
                artist = artist,
                album = null,
                durationMs = durationMs,
                artworkUri = artwork,
                playbackUri = "$base/v1/tracks/$trackId/stream?app_name=ExpressiveMusic",
                sourceId = id,
                sourceName = this.title,
            )
        }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.longVal(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull
}
