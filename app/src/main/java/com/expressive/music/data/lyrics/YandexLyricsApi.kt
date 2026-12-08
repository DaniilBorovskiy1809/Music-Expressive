package com.expressive.music.data.lyrics

import com.expressive.music.data.model.Lyrics
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.ApiServices
import com.expressive.music.data.net.gobj
import com.expressive.music.data.net.gstr
import com.expressive.music.data.source.YandexSession
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive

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

        val root = runCatching {
            ApiServices.yandexLyrics.lyrics(
                trackId = trackId,
                headers = mapOf(
                    "Authorization" to "OAuth $token",
                    "X-Yandex-Music-Client" to "YandexMusicAndroid/24023621",
                    "Accept-Language" to "ru",
                    "User-Agent" to "Yandex-Music-API",
                ),
            )
        }.getOrNull() ?: return null

        val result = root.get("result")
        val text = when (result) {
            is JsonPrimitive -> result.asString
            is JsonObject -> result.gstr("lyrics")
                ?: result.gstr("text")
                ?: result.gstr("plainLyrics")
                ?: result.gstr("syncedLyrics")
            else -> root.gstr("lyrics") ?: root.gstr("text")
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
}