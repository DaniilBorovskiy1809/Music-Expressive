package com.expressive.music.data.lyrics

import com.expressive.music.data.model.Lyrics
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.ApiServices
import com.expressive.music.data.net.glong
import com.expressive.music.data.net.gobjects
import com.expressive.music.data.net.gstr
import com.google.gson.JsonObject
import kotlin.math.abs

/**
 * Многоисточниковый парсер текстов в стиле Spotify:
 * 1) lrclib.net (/api/get + /api/search с очисткой названия и приоритетом синхронизированных .lrc)
 * 2) lyrics.ovh (резервный источник для обычного текста)
 */
object LrclibApi {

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
        runCatching {
            ApiServices.lrclib.get(
                trackName = cleanedTitle,
                artistName = artist,
                albumName = track.album?.takeIf { it.isNotBlank() },
                durationSeconds = durationSec,
            )
        }.getOrNull()
            ?.let(::fromJson)
            ?.takeIf { it.isSynced || !it.plain.isNullOrBlank() }
            ?.let { return it }

        // 2) Поиск в lrclib.net с приоритетом syncedLyrics и ближайшей длительности
        val array = runCatching {
            ApiServices.lrclib.search(
                query = "$artist $cleanedTitle".trim(),
                limit = 8,
            )
        }.getOrNull()
        if (array != null) {
            val candidates = array.gobjects()
                .mapNotNull { obj ->
                    val lyrics = fromJson(obj) ?: return@mapNotNull null
                    val itemDuration = obj.glong("duration")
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
        val obj = runCatching {
            ApiServices.lyricsOvh.get(artist, title)
        }.getOrNull() ?: return null
        val text = obj.gstr("lyrics")?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return Lyrics(plain = text, synced = emptyList(), source = "lyrics.ovh")
    }

    private fun fromJson(element: JsonObject): Lyrics? {
        val plain = element.gstr("plainLyrics")?.takeIf { it.isNotBlank() }
        val syncedRaw = element.gstr("syncedLyrics")?.takeIf { it.isNotBlank() }
        if (plain == null && syncedRaw == null) return null
        val synced = syncedRaw?.let { LrcParser.parse(it) }.orEmpty()
        if (plain == null && synced.isEmpty()) return null
        return Lyrics(plain = plain ?: synced.joinToString("\n") { it.text }, synced = synced, source = "lrclib")
    }
}