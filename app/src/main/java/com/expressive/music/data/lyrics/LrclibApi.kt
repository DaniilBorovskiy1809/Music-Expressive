package com.expressive.music.data.lyrics

import com.expressive.music.data.model.Lyrics
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * lrclib.net — открытая библиотека текстов с синхронизацией (без ключей API).
 * Результат кэшируется в базе и в локальных .lrc-файлах.
 */
object LrclibApi {

    private const val BASE = "https://lrclib.net"

    suspend fun fetch(track: Track): Lyrics? {
        val title = track.title.trim()
        if (title.isBlank()) return null
        val artist = track.artist.trim().ifBlank { "unknown" }

        val direct = buildUrl(
            "/api/get",
            listOfNotNull(
                "track_name" to title,
                "artist_name" to artist,
                track.album?.takeIf { it.isNotBlank() }?.let { "album_name" to it },
                track.durationMs?.takeIf { it > 1000 }?.let { "duration" to (it / 1000).toString() },
            ),
        )
        runCatching { Http.bodyString(direct) }
            .getOrNull()
            ?.let { body -> parseSingle(body) }
            ?.let { return it }

        val search = buildUrl("/api/search", listOf("q" to "$artist $title".trim(), "limit" to "5"))
        val searchBody = runCatching { Http.bodyString(search) }.getOrNull() ?: return null
        val array = runCatching { Http.json.parseToJsonElement(searchBody) }.getOrNull() as? JsonArray ?: return null
        return array
            .filterIsInstance<JsonObject>()
            .firstNotNullOfOrNull { fromJson(it) }
    }

    private fun buildUrl(path: String, params: List<Pair<String, String>>): String {
        val builder = (BASE + path).toHttpUrlOrNull()!!.newBuilder()
        params.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build().toString()
    }

    private fun parseSingle(body: String): Lyrics? {
        val element = runCatching { Http.json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return null
        return fromJson(element)
    }

    private fun fromJson(element: JsonObject): Lyrics? {
        val plain = (element["plainLyrics"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val syncedRaw = (element["syncedLyrics"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        if (plain == null && syncedRaw == null) return null
        val synced = syncedRaw?.let { LrcParser.parse(it) }.orEmpty()
        if (plain == null && synced.isEmpty()) return null
        return Lyrics(plain = plain ?: synced.joinToString("\n") { it.text }, synced = synced, source = "lrclib")
    }
}
