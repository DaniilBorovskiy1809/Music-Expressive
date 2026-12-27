package com.expressive.music.data.source

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import java.io.ByteArrayOutputStream
import kotlin.math.min

/** Снимок фактических параметров декодера ExoPlayer для активного трека. */
data class AudioFormatSnapshot(
    val trackId: String,
    val codec: String? = null,
    val bitrateKbps: Int? = null,
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
)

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
    val qualityTag: String? = null,
    val hifiAvailable: Boolean = false,
)

/** Определяет источник и фактическое качество потока для любого Track. */
object StreamInspector {

    private const val HTTP_PROBE_READ_LIMIT = 256 * 1024

    suspend fun inspect(
        context: Context,
        track: Track,
        activeFormat: AudioFormatSnapshot? = null,
    ): StreamProbe? = withContext(Dispatchers.IO) {
        val uri = track.playbackUri
        val matchingActive = activeFormat?.takeIf { it.trackId == track.id }

        if (track.isLocal || uri.startsWith("file:") || uri.startsWith("content:")) {
            val local = runCatching {
                LocalAudioInspector.probeLocalFile(context, uri, track.durationMs)
            }.getOrNull() ?: StreamProbe(provider = "Устройство", note = "Локальный файл")
            return@withContext mergeWithActive(local, matchingActive)
        }

        val lazyUri = track.sourcePlaybackUri?.takeIf(NewPipeBridge::isLazyUri)
            ?: uri.takeIf(NewPipeBridge::isLazyUri)
            ?: yandexLazyUri(track, uri)

        if (lazyUri != null) {
            var errorNote: String? = null
            val base = try {
                NewPipeBridge.inspect(lazyUri)
            } catch (e: Throwable) {
                errorNote = e.message
                null
            }
            if (base == null) {
                val fallback = if (matchingActive != null) {
                    StreamProbe(
                        provider = track.sourceName.ifBlank { "Онлайн" },
                        codec = matchingActive.codec,
                        bitrateKbps = matchingActive.bitrateKbps,
                        sampleRateHz = matchingActive.sampleRateHz,
                        bitDepth = matchingActive.bitDepth,
                        note = errorNote,
                    )
                } else if (!errorNote.isNullOrBlank()) {
                    StreamProbe(
                        provider = track.sourceName.ifBlank { "Онлайн" },
                        note = errorNote,
                    )
                } else {
                    null
                }
                return@withContext fallback
            }

            var merged = mergeWithActive(base, matchingActive)
            val needsMoreDetails = merged.codec.isNullOrBlank() ||
                (merged.bitrateKbps == null && merged.sampleRateHz == null)
            val resolvedUrl = merged.resolvedUrl
            val isYandex = lazyUri.startsWith(YandexMusicSource.PREFIX)
            if (needsMoreDetails && !isYandex && !resolvedUrl.isNullOrBlank() && Http.isHttpUrl(resolvedUrl) &&
                !resolvedUrl.contains("#deezer=") &&
                !resolvedUrl.contains(YandexMusicSource.ENCRYPTED_FRAGMENT)
            ) {
                val httpExtra = runCatching {
                    withTimeoutOrNull(5_000L) {
                        probeHttp(
                            url = resolvedUrl,
                            track = track,
                            activeFormat = matchingActive,
                            extraHeaders = EclipsePluginManager.headersForResolvedUrl(resolvedUrl),
                        )
                    }
                }.getOrNull()
                if (httpExtra != null) {
                    merged = merged.copy(
                        codec = merged.codec ?: httpExtra.codec,
                        bitrateKbps = merged.bitrateKbps ?: httpExtra.bitrateKbps,
                        sampleRateHz = merged.sampleRateHz ?: httpExtra.sampleRateHz,
                        bitDepth = merged.bitDepth ?: httpExtra.bitDepth,
                    )
                }
            }
            return@withContext merged
        }

        if (uri.contains(YandexMusicSource.ENCRYPTED_FRAGMENT)) {
            // Зашифрованный поток нельзя исследовать HTTP-пробой: это шифротекст.
            return@withContext matchingActive?.let {
                StreamProbe(
                    provider = track.sourceName.ifBlank { "Прямой поток" },
                    codec = it.codec,
                    bitrateKbps = it.bitrateKbps,
                    sampleRateHz = it.sampleRateHz,
                    bitDepth = it.bitDepth,
                )
            }
        }

        if (Http.isHttpUrl(uri)) {
            return@withContext probeHttp(uri, track, matchingActive)
        }

        matchingActive?.let {
            StreamProbe(
                provider = track.sourceName.ifBlank { "Прямой поток" },
                codec = it.codec,
                bitrateKbps = it.bitrateKbps,
                sampleRateHz = it.sampleRateHz,
                bitDepth = it.bitDepth,
            )
        }
    }


    private fun yandexLazyUri(track: Track, uri: String): String? {
        val isYandex = track.sourceId == YandexMusicSource.SOURCE_ID ||
            uri.contains(YandexMusicSource.ENCRYPTED_FRAGMENT) ||
            uri.contains("strm.yandex", ignoreCase = true)
        if (!isYandex) return null
        val key = track.id.removePrefix("yandex:").takeIf {
            track.id.startsWith("yandex:") && it.isNotBlank()
        }
        return key?.let { YandexMusicSource.PREFIX + it }
    }

    private fun mergeWithActive(probe: StreamProbe, active: AudioFormatSnapshot?): StreamProbe {
        if (active == null) return probe
        return probe.copy(
            codec = probe.codec ?: active.codec,
            bitrateKbps = probe.bitrateKbps ?: active.bitrateKbps,
            sampleRateHz = probe.sampleRateHz ?: active.sampleRateHz,
            bitDepth = probe.bitDepth ?: active.bitDepth,
        )
    }

    internal suspend fun probeHttp(
        url: String,
        track: Track? = null,
        activeFormat: AudioFormatSnapshot? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ): StreamProbe? = withContext(Dispatchers.IO) {
        val providerName = track?.sourceName?.takeIf { it.isNotBlank() } ?: "Прямой поток"
        val cleanUrl = url.substringBefore('#')
        val extension = cleanUrl.substringBefore('?').substringAfterLast('.', "").lowercase()
        val byExtension = when (extension) {
            "flac" -> "FLAC"
            "mp3" -> "MP3"
            "m4a", "mp4", "aac" -> "AAC/M4A"
            "ogg", "oga" -> "OGG"
            "opus" -> "Opus"
            "wav" -> "WAV"
            "webm" -> "WebM"
            "m3u8" -> "HLS"
            else -> null
        }

        var contentType: String? = null
        var totalLength: Long? = null
        var headerInfo: LocalAudioInspector.AudioHeaderInfo? = null
        var finalUrl = cleanUrl

        runCatching {
            val reqBuilder = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", Http.BROWSER_USER_AGENT)
                .header("Accept", "*/*")
                .header("Range", "bytes=0-${HTTP_PROBE_READ_LIMIT - 1}")
            extraHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }
            if (cleanUrl.contains("googlevideo.com") || cleanUrl.contains("youtube.com")) {
                reqBuilder.header("Referer", "https://www.youtube.com/")
                reqBuilder.header("Origin", "https://www.youtube.com")
            }

            Http.newCall(reqBuilder.build()).use { response ->
                finalUrl = response.request.url.toString()
                contentType = response.header("Content-Type")
                totalLength = parseTotalLength(response.header("Content-Range"), response.header("Content-Length"))

                val body = response.body
                if (response.isSuccessful && body != null && !finalUrl.contains(".m3u8", ignoreCase = true)) {
                    val bytes = readPrefix(body.byteStream(), HTTP_PROBE_READ_LIMIT)
                    headerInfo = LocalAudioInspector.parseHeaderBytes(
                        data = bytes,
                        contentLength = totalLength,
                        fallbackDurationMs = track?.durationMs,
                    )
                }
            }
        }

        val byMime = contentType
            ?.let(LocalAudioInspector::formatMimeToCodec)
            ?.takeIf { it != "OCTET-STREAM" && it != "BINARY" }

        var codec = activeFormat?.codec ?: headerInfo?.codec ?: byMime ?: byExtension
        var bitrateKbps = activeFormat?.bitrateKbps ?: headerInfo?.bitrateKbps
        var sampleRateHz = activeFormat?.sampleRateHz ?: headerInfo?.sampleRateHz
        var bitDepth = activeFormat?.bitDepth ?: headerInfo?.bitDepth

        if (bitrateKbps == null && totalLength != null && totalLength!! > 0L &&
            track?.durationMs != null && track.durationMs > 0L
        ) {
            bitrateKbps = ((totalLength!! * 8L) / track.durationMs).toInt().takeIf { it > 0 }
        }

        // Если это прямой поток без HLS/расширения (напр. AAC/M4A или MP4),
        // пробуем MediaExtractor как запасной вариант для частоты и битрейта.
        if ((codec == null || (bitrateKbps == null && sampleRateHz == null)) &&
            !finalUrl.contains(".m3u8", ignoreCase = true)
        ) {
            withTimeoutOrNull(4_500L) {
                runCatching {
                    val extractor = MediaExtractor()
                    try {
                        val hdrs = HashMap<String, String>()
                        hdrs["User-Agent"] = Http.BROWSER_USER_AGENT
                        hdrs.putAll(extraHeaders)
                        extractor.setDataSource(finalUrl, hdrs)
                        for (i in 0 until extractor.trackCount) {
                            val format = extractor.getTrackFormat(i)
                            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                            if (!mime.startsWith("audio/")) continue
                            if (codec == null) codec = LocalAudioInspector.formatMimeToCodec(mime)
                            if (sampleRateHz == null && format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sampleRateHz = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).takeIf { it > 0 }
                            }
                            if (bitrateKbps == null && format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                                bitrateKbps = (format.getInteger(MediaFormat.KEY_BIT_RATE) / 1000).takeIf { it > 0 }
                            }
                            break
                        }
                    } finally {
                        runCatching { extractor.release() }
                    }
                }
            }
        }

        StreamProbe(
            provider = providerName,
            codec = codec,
            bitrateKbps = bitrateKbps,
            sampleRateHz = sampleRateHz,
            bitDepth = bitDepth,
            resolvedUrl = finalUrl,
            preview = track?.isPreview == true,
        )
    }

    private fun parseTotalLength(contentRange: String?, contentLength: String?): Long? {
        if (!contentRange.isNullOrBlank()) {
            val total = contentRange.substringAfterLast('/', "").trim().toLongOrNull()
            if (total != null && total > 0L) return total
        }
        return contentLength?.trim()?.toLongOrNull()?.takeIf { it > 0L }
    }

    private fun readPrefix(stream: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream(min(maxBytes, 32768))
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val n = stream.read(buf, 0, min(buf.size, maxBytes - total))
            if (n <= 0) break
            out.write(buf, 0, n)
            total += n
        }
        return out.toByteArray()
    }
}
