package com.expressive.music.data.source

import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import com.expressive.music.util.int
import com.expressive.music.util.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Радио: открытый каталог radio-browser.info (несколько зеркал, без ключей).
 */
class RadioSource : MusicSource {

    override val id: String = "radio"
    override val title: String = "Радио"

    private val mirrors = listOf(
        "https://de1.api.radio-browser.info",
        "https://fi1.api.radio-browser.info",
        "https://at1.api.radio-browser.info",
        "https://nl1.api.radio-browser.info",
    )

    override suspend fun search(query: String, limit: Int): List<Track> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val path = "/json/stations/search"
        val params = mapOf(
            "name" to q,
            "limit" to limit.toString(),
            "hidebroken" to "true",
            "order" to "votes",
            "reverse" to "true",
        )
        return request(path, params).mapNotNull { it.toTrack() }.take(limit)
    }

    /** Топ станций для главного экрана. */
    suspend fun top(limit: Int = 20): List<Track> =
        request("/json/stations/topvote/$limit", mapOf("hidebroken" to "true"))
            .mapNotNull { it.toTrack() }

    override suspend fun resolveUrl(url: String): List<Track> {
        val encoded = java.net.URLEncoder.encode(url, "UTF-8")
        return runCatching { request("/json/stations/byurl/$encoded", emptyMap()) }
            .getOrDefault(emptyList())
            .mapNotNull { it.toTrack() }
    }

    private suspend fun request(path: String, params: Map<String, String>): List<JsonObject> {
        for (mirror in mirrors) {
            val builder = "$mirror$path".toHttpUrlOrNull()?.newBuilder() ?: continue
            params.forEach { (key, value) -> builder.addQueryParameter(key, value) }
            val result = runCatching {
                val body = Http.bodyString(builder.build().toString())
                val element = Http.json.parseToJsonElement(body)
                (element as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
            }.getOrNull()
            if (result != null) return result
        }
        return emptyList()
    }

    private fun JsonObject.toTrack(): Track? {
        val stream = str("url_resolved")?.takeIf { it.startsWith("http") } ?: str("url") ?: return null
        val name = str("name") ?: return null
        val tags = str("tags").orEmpty().split(',', ';')
            .map { it.trim() }.filter { it.length in 2..24 }.take(3)
        val country = str("country")
        val codec = str("codec")?.lowercase()
        val bitrate = int("bitrate")?.takeIf { it > 0 }
        val subtitle = buildList {
            if (tags.isNotEmpty()) addAll(tags) else if (!country.isNullOrBlank()) add(country)
            if (codec != null) add(codec + (bitrate?.let { " $it kbps" } ?: ""))
        }.distinct().joinToString(" · ")

        return Track(
            id = "radio:${str("stationuuid") ?: stream.hashCode().toUInt()}",
            title = name,
            artist = subtitle.ifBlank { "Прямой эфир" },
            album = country,
            durationMs = null,
            artworkUri = str("favicon")?.takeIf { it.startsWith("http") },
            playbackUri = stream,
            sourceId = id,
            sourceName = title,
            isLive = true,
        )
    }
}
