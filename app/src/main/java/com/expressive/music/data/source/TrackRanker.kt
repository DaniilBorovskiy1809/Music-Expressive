package com.expressive.music.data.source

import com.expressive.music.data.model.Track
import kotlin.math.min

/**
 * Ранжирование результатов поиска по точному соответствию запросу пользователя.
 * Чистый Kotlin → покрыт unit-тестами.
 */
object TrackRanker {

    private val splitRegex = Regex("""[^\p{L}\p{N}]+""")

    fun tokenize(text: String): List<String> = text
        .lowercase()
        .split(splitRegex)
        .filter { it.length >= 2 }

    fun score(track: Track, query: String): Int {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return 0

        val title = track.title.lowercase().trim()
        val artist = track.artist.lowercase().trim()
        val combined = "$artist $title"

        var points = 0

        // Точное или префиксное совпадение названия
        when {
            title == q || combined == q -> points += 140
            title.startsWith(q) || combined.startsWith(q) -> points += 90
            title.contains(q) || combined.contains(q) -> points += 65
        }

        // Пословное совпадение (важно для запросов вида "артист название")
        val qTokens = tokenize(q)
        if (qTokens.isNotEmpty()) {
            val trackTokens = tokenize(combined).toSet()
            val matched = qTokens.count { qt -> trackTokens.any { tt -> tt == qt || tt.startsWith(qt) } }
            val ratio = matched.toFloat() / qTokens.size.toFloat()
            points += (ratio * 80).toInt()
            if (matched == qTokens.size) points += 35
        }

        // Приоритет полноценных треков над 30-секундными превью
        val dur = track.durationMs ?: 0L
        when {
            dur >= 90_000L -> points += 35
            dur in 1L..45_000L -> points -= 30
        }

        // Приоритет источников
        points += when (track.sourceId) {
            "monochrome" -> 28
            "yandex" -> 26
            "local" -> 25
            "ytmusic" -> 22
            "soundcloud" -> 18
            "audius" -> 16
            "archive" -> 10
            "itunes" -> -10
            else -> 0
        }

        // Небольшой штраф за слишком длинные миксы/часовые записи при обычном поиске
        if (dur > 15 * 60_000L) points -= 20

        return points
    }

    fun rank(tracks: List<Track>, query: String, limit: Int = tracks.size): List<Track> {
        if (tracks.isEmpty()) return emptyList()
        return tracks
            .sortedByDescending { score(it, query) }
            .take(min(limit, tracks.size))
    }
}
