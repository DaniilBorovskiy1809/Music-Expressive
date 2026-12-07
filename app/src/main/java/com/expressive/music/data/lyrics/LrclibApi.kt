package com.expressive.music.data.lyrics

import com.expressive.music.data.model.Lyrics
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.math.abs

/**
 * Многоисточниковый парсер текстов в стиле Spotify:
 * 1) lrclib.net (/api/get + /api/search с очисткой названия и приоритетом синхронизированных .lrc)
 * 2) lyrics.ovh (резервный источник для обычного текста)
 */
object LrclibApi {

    private const val BASE = "https://lrclib.net"
    private val noiseRegex = Regex(
        """(?i)\s*[\[(](official\s*(music\s*)?video|official\s*audio|lyric\s*video|lyrics|remastered.*|feat\.?.*|ft\.?.*|hd|4k|audio|live.*|visualizer)[\])]""",
    )
    private val featRegex = Regex("""(?i)\s+(feat\.?|ft\.?)\s+.*$""")

    fun cleanTitle(raw: String): String = raw
        .replace(noiseRegex, "")
        .replace(featRegex, "")
        .replace(Regex("""\s{2,}"""), " ")
        .trim()

    suspend fun fetch(track: Track): Lyrics? {
        val rawTitle = track.title.trim()
        if (rawTitle.isBlank()) return null
        val cleanedTitle = cleanTitle(rawTitle).ifBlank { rawTitle }
        val artist = track.artist.trim().ifBlank { "unknown" }
        val durationSec = track.durationMs?.takeIf { it > 1000 }?.div(1000)

        // 1) Точный запрос в lrclib.net (сначала очищенное название)
        val direct = buildUrl(
            "/api/get",
            listOfNotNull(
                "track_name" to cleanedTitle,
                "artist_name" to artist,
                track.album?.takeIf { it.isNotBlank() }?.let { "album_name" to it },
                durationSec?.let { "duration" to it.toString() },
            ),
        )
        runCatching { Http.bodyString(direct) }
            .getOrNull()
            ?.let { body -> parseSingle(body) }
            ?.takeIf { it.isSynced || !it.plain.isNullOrBlank() }
            ?.let { return it }

        // 2) Поиск в lrclib.net с приоритетом syncedLyrics и ближайшей длительности
        val search = buildUrl(
            "/api/search",
            listOf("q" to "$artist $cleanedTitle".trim(), "limit" to "8"),
        )
        val searchBody = runCatching { Http.bodyString(search) }.getOrNull()
        val array = searchBody?.let { runCatching { Http.json.parseToJsonElement(it) }.getOrNull() as? JsonArray }
        if (array != null) {
            val candidates = array
                .filterIsInstance<JsonObject>()
                .mapNotNull { obj ->
                    val lyrics = fromJson(obj) ?: return@mapNotNull null
                    val itemDuration = (obj["duration"] as? JsonPrimitive)?.doubleOrNull?.toLong()
                    val durationPenalty = if (durationSec != null && itemDuration != null) {
                        abs(durationSec - itemDuration)
                    } else {
                        0L
                    }
                    Triple(lyrics, lyrics.isSynced, durationPenalty)
                }
                .sortedWith(compareByDescending<Triple<Lyrics, Boolean, Long>> { it.second }.thenBy { it.third })

            candidates.firstOrNull()?.first?.let { return it }
        }

        // 3) Резервный источник: api.lyrics.ovh
        return fetchLyricsOvh(artist, cleanedTitle)
    }

    private suspend fun fetchLyricsOvh(artist: String, title: String): Lyrics? {
        if (artist.equals("unknown", ignoreCase = true) || artist.isBlank()) return null
        val url = "https://api.lyrics.ovh/v1/".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addPathSegment(artist)
            ?.addPathSegment(title)
            ?.build()
            ?.toString()
            ?: return null
        val body = runCatching { Http.bodyString(url) }.getOrNull() ?: return null
        val obj = runCatching { Http.json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return null
        val text = (obj["lyrics"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return Lyrics(plain = text, synced = emptyList(), source = "lyrics.ovh")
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
