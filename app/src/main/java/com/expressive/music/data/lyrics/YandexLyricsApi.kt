package com.expressive.music.data.lyrics

import com.expressive.music.data.model.Lyrics
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import com.expressive.music.data.source.YandexSession
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Тексты из Яндекс Музыки. Официальный endpoint требует OAuth-токен,
 * поэтому источник молча пропускается, если пользователь не вошёл в аккаунт.
 */
object YandexLyricsApi {

    suspend fun fetch(track: Track): Lyrics? {
        val token = YandexSession.token?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val rawId = track.id.removePrefix("yandex:")
            .ifBlank { track.playbackUri.removePrefix("yandex://") }
        val trackId = rawId.substringBefore(':').substringBefore('|').trim()
        if (trackId.isBlank()) return null

        val body = runCatching {
            Http.bodyString(
                "https://api.music.yandex.net/tracks/$trackId/lyrics",
                mapOf(
                    "Authorization" to "OAuth $token",
                    "X-Yandex-Music-Client" to "YandexMusicAndroid/24023621",
                    "Accept-Language" to "ru",
                    "User-Agent" to "Yandex-Music-API",
                ),
            )
        }.getOrNull() ?: return null

        val root = runCatching { Http.json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return null
        val result = root["result"]
        val text = when (result) {
            is JsonPrimitive -> result.contentOrNull
            is JsonObject -> result.string("lyrics")
                ?: result.string("text")
                ?: result.string("plainLyrics")
                ?: result.string("syncedLyrics")
            else -> root.string("lyrics") ?: root.string("text")
        }?.trim()?.takeIf { it.isNotBlank() } ?: return null

        val synced = if (text.contains('[')) LrcParser.parse(text) else emptyList()
        return Lyrics(
            plain = if (synced.isNotEmpty()) {
                synced.joinToString("\n") { it.text }
            } else {
                text
            },
            synced = synced,
            source = "Яндекс Музыка",
        )
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull
}
