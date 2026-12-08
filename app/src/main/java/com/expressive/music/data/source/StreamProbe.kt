package com.expressive.music.data.source

import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * Реальные параметры аудиопотока, которые удалось определить у источника.
 * Используется диалогом «Информация о треке».
 */
data class StreamProbe(
    val provider: String,
    val codec: String? = null,
    val bitrateKbps: Int? = null,
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
    val note: String? = null,
    val resolvedUrl: String? = null,
    val preview: Boolean = false,
)

/** Определяет источник и фактическое качество потока для любого Track. */
object StreamInspector {

    suspend fun inspect(track: Track): StreamProbe? = withContext(Dispatchers.IO) {
        val uri = track.playbackUri
        when {
            uri.startsWith(YandexMusicSource.PREFIX) -> YandexMusicSource.inspect(uri)
            uri.startsWith(MonochromeTidalSource.PREFIX) -> MonochromeTidalSource.inspect(uri)
            NewPipeBridge.isLazyUri(uri) -> NewPipeBridge.inspect(uri)
            track.isLocal || uri.startsWith("file:") || uri.startsWith("content:") ->
                StreamProbe(provider = "Устройство", note = "Локальный файл")

            Http.isHttpUrl(uri) -> probeHttp(uri)
            else -> null
        }
    }

    private suspend fun probeHttp(url: String): StreamProbe? {
        val extension = url.substringBefore('?').substringAfterLast('.', "").lowercase()
        val byExtension = when (extension) {
            "flac" -> "FLAC"
            "mp3" -> "MP3"
            "m4a", "mp4", "aac" -> "AAC/M4A"
            "ogg", "oga", "opus" -> "OGG/Opus"
            "wav" -> "WAV"
            "webm" -> "WebM"
            else -> null
        }
        val contentType = runCatching {
            val request = Request.Builder().url(url).head().build()
            Http.newCall(request).use { response -> response.header("Content-Type") }
        }.getOrNull()
        val byMime = contentType
            ?.substringAfter("audio/", "")
            ?.substringBefore(';')
            ?.takeIf { it.isNotBlank() }
        return StreamProbe(
            provider = "Прямой поток",
            codec = byMime ?: byExtension,
        )
    }
}
