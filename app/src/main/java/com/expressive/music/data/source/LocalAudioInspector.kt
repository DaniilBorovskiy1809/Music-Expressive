package com.expressive.music.data.source

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioFormat
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import android.util.Size
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import kotlin.math.min

/**
 * Извлекает встроенные обложки и технические параметры аудио (кодек, битрейт,
 * частоту дискретизации, разрядность) из локальных файлов (FLAC, MP3, OGG, Opus,
 * M4A, WAV) и заголовков удалённых потоков.
 *
 * Решает две типичные проблемы Android:
 *  1. MediaStore albumart и MediaMetadataRetriever часто не отдают обложку FLAC
 *     (METADATA_BLOCK_PICTURE) или SAF-файлов — парсим блоки потока напрямую.
 *  2. Локальные файлы ранее не проверялись на битрейт/частоту/битность.
 */
object LocalAudioInspector {

    private const val MAX_COVER_SCAN_BYTES = 16 * 1024 * 1024
    private const val MAX_HEADER_PROBE_BYTES = 256 * 1024
    private const val LOCAL_ART_SCHEME = "localart"

    data class AudioHeaderInfo(
        val codec: String? = null,
        val bitrateKbps: Int? = null,
        val sampleRateHz: Int? = null,
        val bitDepth: Int? = null,
        val durationMs: Long? = null,
    )

    fun buildLocalArtUri(playbackUri: String, albumId: Long? = null): String {
        val builder = Uri.Builder()
            .scheme(LOCAL_ART_SCHEME)
            .authority("audio")
            .appendQueryParameter("uri", playbackUri)
        if (albumId != null && albumId > 0L) {
            builder.appendQueryParameter("albumId", albumId.toString())
        }
        return builder.build().toString()
    }

    fun isLocalArtUri(uri: String?): Boolean =
        !uri.isNullOrBlank() && uri.startsWith("$LOCAL_ART_SCHEME://")

    fun parseLocalArtUri(uri: Uri): Pair<Uri?, Long?> {
        val rawPlayback = uri.getQueryParameter("uri")?.takeIf { it.isNotBlank() }
        val albumId = uri.getQueryParameter("albumId")?.toLongOrNull()?.takeIf { it > 0L }
        return rawPlayback?.let(Uri::parse) to albumId
    }

    /**
     * Возвращает кэшированный файл обложки (если уже извлечён) или извлекает
     * его из локального аудиофайла / MediaStore. Работает на IO.
     */
    fun getOrExtractCoverFile(
        context: Context,
        audioUri: Uri?,
        albumId: Long? = null,
    ): File? {
        val key = "${audioUri?.toString().orEmpty()}|${albumId ?: 0L}"
        val cacheDir = File(context.cacheDir, "local_art").apply { mkdirs() }
        val hash = key.hashCode().toUInt().toString(16)
        val cached = File(cacheDir, "$hash.img")
        if (cached.exists() && cached.length() > 0L) return cached

        val marker = File(cacheDir, "$hash.none")
        if (marker.exists() && System.currentTimeMillis() - marker.lastModified() < 6 * 60 * 60 * 1000L) {
            return null
        }

        val bytes = extractCoverBytes(context, audioUri, albumId)
        if (bytes != null && bytes.isNotEmpty()) {
            val tmp = File(cacheDir, "$hash.tmp")
            runCatching {
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(cached)) {
                    cached.writeBytes(bytes)
                    tmp.delete()
                }
                marker.delete()
                return cached
            }
        }
        runCatching { marker.writeBytes(ByteArray(0)) }
        return null
    }

    /**
     * Быстро разрешает `localart://` в `file://` для MediaSession / уведомлений,
     * не блокируя главный поток, если файл уже закэширован или может быть прочитан.
     */
    fun resolvePlayableArtUri(context: Context, artworkUri: String?): String? {
        if (artworkUri.isNullOrBlank()) return null
        if (!isLocalArtUri(artworkUri)) return artworkUri
        val parsed = runCatching { Uri.parse(artworkUri) }.getOrNull() ?: return null
        val (audioUri, albumId) = parseLocalArtUri(parsed)
        return getOrExtractCoverFile(context, audioUri, albumId)?.let { Uri.fromFile(it).toString() }
    }

    fun resolveAudioUriForAlbumArt(context: Context, albumArtUri: Uri): Pair<Uri?, Long?> {
        val albumId = albumArtUri.lastPathSegment?.toLongOrNull()?.takeIf { it > 0L } ?: return null to null
        val projection = arrayOf(MediaStore.Audio.Media._ID)
        val selection = "${MediaStore.Audio.Media.ALBUM_ID} = ?"
        val selectionArgs = arrayOf(albumId.toString())
        val audioUri = runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(0)
                    ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                } else {
                    null
                }
            }
        }.getOrNull()
        return audioUri to albumId
    }

    fun extractCoverBytes(
        context: Context,
        audioUri: Uri?,
        albumId: Long? = null,
    ): ByteArray? {
        if (audioUri != null) {
            // 1. Встроенный парсер FLAC / Ogg / Opus / ID3v2 — особенно важен для FLAC.
            runCatching {
                openInputStream(context, audioUri)?.use { stream ->
                    extractEmbeddedPictureFromStream(stream)
                }
            }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }

            // 2. Системный MediaMetadataRetriever (хорошо читает MP3, M4A, AAC).
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(context, audioUri)
                mmr.embeddedPicture?.takeIf { it.isNotEmpty() }?.let { return it }
            } catch (_: Throwable) {
            } finally {
                runCatching { mmr.release() }
            }

            // 3. Android 10+ MediaStore thumbnail.
            if (Build.VERSION.SDK_INT >= 29 && audioUri.scheme == "content" &&
                audioUri.authority == MediaStore.AUTHORITY
            ) {
                runCatching {
                    val bmp = context.contentResolver.loadThumbnail(audioUri, Size(512, 512), null)
                    val out = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
                    bmp.recycle()
                    out.toByteArray()
                }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
            }
        }

        // 4. Резерв через MediaStore albumart, если передан albumId.
        if (albumId != null && albumId > 0L) {
            val artUri = ContentUris.withAppendedId(
                Uri.parse("content://media/external/audio/albumart"),
                albumId,
            )
            runCatching {
                context.contentResolver.openInputStream(artUri)?.use { it.readBytes() }
            }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        }

        return null
    }

    /**
     * Полный разбор качества локального аудиофайла: FLAC STREAMINFO + MediaExtractor +
     * MediaMetadataRetriever + расчёт битрейта по размеру и длительности.
     */
    fun probeLocalFile(
        context: Context,
        uriString: String,
        fallbackDurationMs: Long? = null,
    ): StreamProbe {
        val uri = Uri.parse(uriString)
        val fileSizeBytes = queryFileSize(context, uri)

        val streamHeader = runCatching {
            openInputStream(context, uri)?.use { stream ->
                val head = readAtMost(stream, MAX_HEADER_PROBE_BYTES)
                parseHeaderBytes(head, contentLength = fileSizeBytes, fallbackDurationMs = fallbackDurationMs)
            }
        }.getOrNull()

        var codec: String? = streamHeader?.codec
        var bitrateKbps: Int? = streamHeader?.bitrateKbps
        var sampleRateHz: Int? = streamHeader?.sampleRateHz
        var bitDepth: Int? = streamHeader?.bitDepth
        var durationMs: Long? = streamHeader?.durationMs ?: fallbackDurationMs

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (!mime.startsWith("audio/")) continue

                if (codec == null) codec = formatMimeToCodec(mime)
                if (sampleRateHz == null && format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    sampleRateHz = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).takeIf { it > 0 }
                }
                if (bitrateKbps == null && format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                    bitrateKbps = (format.getInteger(MediaFormat.KEY_BIT_RATE) / 1000).takeIf { it > 0 }
                }
                if (durationMs == null && format.containsKey(MediaFormat.KEY_DURATION)) {
                    durationMs = (format.getLong(MediaFormat.KEY_DURATION) / 1000L).takeIf { it > 0L }
                }
                if (bitDepth == null) {
                    bitDepth = extractBitDepth(format)
                }
                break
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { extractor.release() }
        }

        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            if (codec == null) {
                codec = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                    ?.let(::formatMimeToCodec)
            }
            if (bitrateKbps == null) {
                bitrateKbps = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                    ?.toIntOrNull()?.div(1000)?.takeIf { it > 0 }
            }
            if (durationMs == null) {
                durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()?.takeIf { it > 0L }
            }
            if (Build.VERSION.SDK_INT >= 31) {
                if (sampleRateHz == null) {
                    sampleRateHz = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)
                        ?.toIntOrNull()?.takeIf { it > 0 }
                }
                if (bitDepth == null) {
                    bitDepth = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)
                        ?.toIntOrNull()?.takeIf { it > 0 }
                }
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { mmr.release() }
        }

        if (codec == null) {
            codec = codecFromExtension(uriString)
        }
        if (bitrateKbps == null && fileSizeBytes != null && fileSizeBytes > 0L && durationMs != null && durationMs > 0L) {
            val computed = ((fileSizeBytes * 8L) / durationMs).toInt()
            if (computed > 0) bitrateKbps = computed
        }

        return StreamProbe(
            provider = "Устройство",
            codec = codec,
            bitrateKbps = bitrateKbps,
            sampleRateHz = sampleRateHz,
            bitDepth = bitDepth,
            note = "Локальный файл",
        )
    }

    /**
     * Разбирает заголовок первых байтов аудиопотока (FLAC, MP3/ID3, Ogg Vorbis/Opus, WAV).
     * Подходит как для локальных файлов, так и для удалённых HTTP Range-ответов.
     */
    fun parseHeaderBytes(
        data: ByteArray,
        contentLength: Long? = null,
        fallbackDurationMs: Long? = null,
    ): AudioHeaderInfo? {
        if (data.size < 12) return null

        // 1. FLAC: magic "fLaC" (может идти после ID3v2 в редких файлах).
        val flacOffset = findMagicOffset(data, byteArrayOf('f'.code.toByte(), 'L'.code.toByte(), 'a'.code.toByte(), 'C'.code.toByte()))
        if (flacOffset >= 0 && flacOffset + 42 <= data.size) {
            return parseFlacStreamInfo(data, flacOffset, contentLength, fallbackDurationMs)
        }

        // 2. RIFF WAVE
        if (data[0] == 'R'.code.toByte() && data[1] == 'I'.code.toByte() &&
            data[2] == 'F'.code.toByte() && data[3] == 'F'.code.toByte() &&
            data[8] == 'W'.code.toByte() && data[9] == 'A'.code.toByte() &&
            data[10] == 'V'.code.toByte() && data[11] == 'E'.code.toByte()
        ) {
            return parseWaveHeader(data, contentLength, fallbackDurationMs)
        }

        // 3. OggS (Opus / Vorbis / Ogg FLAC)
        if (data[0] == 'O'.code.toByte() && data[1] == 'g'.code.toByte() &&
            data[2] == 'g'.code.toByte() && data[3] == 'S'.code.toByte()
        ) {
            return parseOggHeader(data, contentLength, fallbackDurationMs)
        }

        // 4. ID3v2 + MPEG frame или голый MPEG ADTS/MP3
        val mpegStart = skipId3v2Offset(data)
        parseMp3FrameHeader(data, mpegStart)?.let { info ->
            val bitrate = info.bitrateKbps ?: computeBitrate(contentLength, fallbackDurationMs)
            return info.copy(bitrateKbps = bitrate)
        }

        return null
    }

    /** Извлекает встроенную обложку из потока (FLAC PICTURE, VorbisComment, ID3v2 APIC/PIC). */
    fun extractEmbeddedPictureFromStream(stream: InputStream): ByteArray? {
        val header = readExactOrLess(stream, 16)
        if (header.size < 4) return null

        // Случай A: Чистый FLAC ("fLaC")
        if (header[0] == 'f'.code.toByte() && header[1] == 'L'.code.toByte() &&
            header[2] == 'a'.code.toByte() && header[3] == 'C'.code.toByte()
        ) {
            return extractFlacPictureFromStream(header, stream)
        }

        // Случай B: ID3v2 (MP3, WAV, или FLAC обёрнутый в ID3)
        if (header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() &&
            header[2] == '3'.code.toByte() && header.size >= 10
        ) {
            val tagSize = syncsafe(header, 6)
            if (tagSize in 1..MAX_COVER_SCAN_BYTES) {
                val id3Body = readExactOrLess(stream, tagSize)
                val fullId3 = ByteArray(10 + id3Body.size)
                System.arraycopy(header, 0, fullId3, 0, 10)
                System.arraycopy(id3Body, 0, fullId3, 10, id3Body.size)
                extractId3Picture(fullId3)?.let { return it }
            }
            // Если после ID3 идёт fLaC
            val tail = readExactOrLess(stream, 4)
            if (tail.size == 4 && tail[0] == 'f'.code.toByte() && tail[1] == 'L'.code.toByte() &&
                tail[2] == 'a'.code.toByte() && tail[3] == 'C'.code.toByte()
            ) {
                return extractFlacPictureFromStream(tail, stream)
            }
        }

        // Случай C: Ogg (Opus/Vorbis) — обложка в первых нескольких страницах заголовков
        if (header[0] == 'O'.code.toByte() && header[1] == 'g'.code.toByte() &&
            header[2] == 'g'.code.toByte() && header[3] == 'S'.code.toByte()
        ) {
            val rest = readExactOrLess(stream, 2 * 1024 * 1024)
            val combined = ByteArray(header.size + rest.size)
            System.arraycopy(header, 0, combined, 0, header.size)
            System.arraycopy(rest, 0, combined, header.size, rest.size)
            return extractOggMetadataPicture(combined)
        }

        return null
    }

    // ------------------------------------------------------------------ FLAC

    private fun extractFlacPictureFromStream(initialBytes: ByteArray, stream: InputStream): ByteArray? {
        // initialBytes содержит как минимум 4 байта "fLaC"; оставшиеся байты идут перед stream.
        val prefixRest = initialBytes.copyOfRange(4, initialBytes.size)
        var prefixPos = 0
        fun readBytes(count: Int): ByteArray? {
            if (count <= 0) return ByteArray(0)
            val out = ByteArray(count)
            var filled = 0
            while (filled < count && prefixPos < prefixRest.size) {
                out[filled++] = prefixRest[prefixPos++]
            }
            while (filled < count) {
                val n = stream.read(out, filled, count - filled)
                if (n <= 0) break
                filled += n
            }
            return if (filled == count) out else null
        }

        fun skipBytes(count: Int): Boolean {
            if (count <= 0) return true
            var remaining = count
            val fromPrefix = min(remaining, prefixRest.size - prefixPos)
            prefixPos += fromPrefix
            remaining -= fromPrefix
            val buf = ByteArray(8192)
            while (remaining > 0) {
                val n = stream.read(buf, 0, min(remaining, buf.size))
                if (n <= 0) return false
                remaining -= n
            }
            return true
        }

        var fallbackPicture: ByteArray? = null
        var blocksSeen = 0
        while (blocksSeen < 128) {
            blocksSeen++
            val blockHeader = readBytes(4) ?: break
            val flags = blockHeader[0].toInt() and 0xFF
            val isLast = (flags and 0x80) != 0
            val blockType = flags and 0x7F
            val length = ((blockHeader[1].toInt() and 0xFF) shl 16) or
                ((blockHeader[2].toInt() and 0xFF) shl 8) or
                (blockHeader[3].toInt() and 0xFF)

            if (length < 0 || length > MAX_COVER_SCAN_BYTES) break

            when (blockType) {
                6 -> { // METADATA_BLOCK_PICTURE
                    val payload = readBytes(length) ?: break
                    val parsed = parseFlacPictureBlock(payload)
                    if (parsed != null) {
                        val (picType, imgBytes) = parsed
                        if (picType == 3) return imgBytes // Front Cover
                        if (fallbackPicture == null) fallbackPicture = imgBytes
                    }
                }
                4 -> { // VORBIS_COMMENT
                    if (fallbackPicture == null && length <= 4 * 1024 * 1024) {
                        val payload = readBytes(length) ?: break
                        fallbackPicture = parseVorbisPictureComment(payload)
                    } else {
                        if (!skipBytes(length)) break
                    }
                }
                else -> {
                    if (!skipBytes(length)) break
                }
            }

            if (isLast) break
        }
        return fallbackPicture
    }

    private fun parseFlacPictureBlock(payload: ByteArray): Pair<Int, ByteArray>? {
        if (payload.size < 32) return null
        var pos = 0
        val pictureType = readInt32BE(payload, pos); pos += 4
        val mimeLen = readInt32BE(payload, pos); pos += 4
        if (mimeLen < 0 || pos + mimeLen + 4 > payload.size) return null
        val mime = String(payload, pos, mimeLen, Charsets.US_ASCII)
        pos += mimeLen
        val descLen = readInt32BE(payload, pos); pos += 4
        if (descLen < 0 || pos + descLen + 20 > payload.size) return null
        pos += descLen
        pos += 16 // width, height, depth, indexed colors
        val dataLen = readInt32BE(payload, pos); pos += 4
        if (dataLen <= 0 || pos + dataLen > payload.size) return null
        if (mime == "-->") return null // URI reference, not embedded image bytes
        return pictureType to payload.copyOfRange(pos, pos + dataLen)
    }

    private fun parseVorbisPictureComment(payload: ByteArray): ByteArray? {
        if (payload.size < 8) return null
        var pos = 0
        val vendorLen = readInt32LE(payload, pos); pos += 4
        if (vendorLen < 0 || pos + vendorLen + 4 > payload.size) return null
        pos += vendorLen
        val count = readInt32LE(payload, pos); pos += 4
        if (count < 0 || count > 4096) return null
        repeat(count) {
            if (pos + 4 > payload.size) return null
            val len = readInt32LE(payload, pos); pos += 4
            if (len < 0 || pos + len > payload.size) return null
            val prefix = "metadata_block_picture="
            if (len > prefix.length) {
                val head = String(payload, pos, min(prefix.length, len), Charsets.US_ASCII)
                if (head.equals(prefix, ignoreCase = true)) {
                    val b64 = String(payload, pos + prefix.length, len - prefix.length, Charsets.US_ASCII)
                    val decoded = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                    if (decoded != null) {
                        parseFlacPictureBlock(decoded)?.second?.let { return it }
                    }
                }
            }
            pos += len
        }
        return null
    }

    private fun parseFlacStreamInfo(
        data: ByteArray,
        magicOffset: Int,
        contentLength: Long?,
        fallbackDurationMs: Long?,
    ): AudioHeaderInfo? {
        val headerPos = magicOffset + 4
        if (headerPos + 4 + 34 > data.size) return AudioHeaderInfo(codec = "FLAC")
        val blockType = data[headerPos].toInt() and 0x7F
        if (blockType != 0) return AudioHeaderInfo(codec = "FLAC")
        val infoPos = headerPos + 4
        // STREAMINFO: bytes 10..17 (0-indexed within 34-byte block) contain:
        // 20 bits sample rate, 3 bits (channels-1), 5 bits (bps-1), 36 bits total samples
        val b10 = data[infoPos + 10].toLong() and 0xFF
        val b11 = data[infoPos + 11].toLong() and 0xFF
        val b12 = data[infoPos + 12].toLong() and 0xFF
        val b13 = data[infoPos + 13].toLong() and 0xFF
        val b14 = data[infoPos + 14].toLong() and 0xFF
        val b15 = data[infoPos + 15].toLong() and 0xFF
        val b16 = data[infoPos + 16].toLong() and 0xFF
        val b17 = data[infoPos + 17].toLong() and 0xFF

        val sampleRate = ((b10 shl 12) or (b11 shl 4) or (b12 ushr 4)).toInt()
        val bps = ((((b12 and 0x01L) shl 4) or (b13 ushr 4)) + 1L).toInt()
        val totalSamples = ((b13 and 0x0FL) shl 32) or
            (b14 shl 24) or (b15 shl 16) or (b16 shl 8) or b17

        val durationMs = if (sampleRate > 0 && totalSamples > 0L) {
            (totalSamples * 1000L) / sampleRate
        } else {
            fallbackDurationMs
        }
        val bitrate = computeBitrate(contentLength, durationMs)
        return AudioHeaderInfo(
            codec = "FLAC",
            bitrateKbps = bitrate,
            sampleRateHz = sampleRate.takeIf { it > 0 },
            bitDepth = bps.takeIf { it in 4..64 },
            durationMs = durationMs,
        )
    }

    // ------------------------------------------------------------------ ID3v2 / MP3

    private fun extractId3Picture(data: ByteArray): ByteArray? {
        if (data.size < 10) return null
        if (data[0] != 'I'.code.toByte() || data[1] != 'D'.code.toByte() || data[2] != '3'.code.toByte()) return null
        val major = data[3].toInt() and 0xFF
        val flags = data[4].toInt() and 0xFF
        val tagSize = syncsafe(data, 6)
        if (tagSize <= 0) return null

        val extSize = if ((flags and 0x40) != 0 && data.size >= 14) {
            if (major == 4) syncsafe(data, 10) else readInt32BE(data, 10)
        } else 0

        var pos = 10 + extSize.coerceAtLeast(0)
        val end = min(10 + tagSize, data.size)
        var fallback: ByteArray? = null

        while (pos + 6 <= end) {
            val frameId: String
            val frameSize: Int
            val headerSize: Int
            when (major) {
                2 -> {
                    frameId = String(data, pos, 3, Charsets.ISO_8859_1)
                    frameSize = ((data[pos + 3].toInt() and 0xFF) shl 16) or
                        ((data[pos + 4].toInt() and 0xFF) shl 8) or
                        (data[pos + 5].toInt() and 0xFF)
                    headerSize = 6
                }
                4 -> {
                    if (pos + 10 > end) break
                    frameId = String(data, pos, 4, Charsets.ISO_8859_1)
                    frameSize = syncsafe(data, pos + 4)
                    headerSize = 10
                }
                else -> {
                    if (pos + 10 > end) break
                    frameId = String(data, pos, 4, Charsets.ISO_8859_1)
                    frameSize = readInt32BE(data, pos + 4)
                    headerSize = 10
                }
            }
            if (frameId.isBlank() || frameId[0] == '\u0000' || frameSize <= 0) break
            val bodyStart = pos + headerSize
            val bodyEnd = min(bodyStart + frameSize, end)
            if (bodyStart >= end) break

            if (frameId == "APIC" || frameId == "PIC") {
                val parsed = decodeId3PictureFrame(data, bodyStart, bodyEnd, isV22 = (frameId == "PIC"))
                if (parsed != null) {
                    val (picType, img) = parsed
                    if (picType == 3) return img
                    if (fallback == null) fallback = img
                }
            }
            pos = bodyEnd
        }
        return fallback
    }

    private fun decodeId3PictureFrame(
        data: ByteArray,
        start: Int,
        end: Int,
        isV22: Boolean,
    ): Pair<Int, ByteArray>? {
        if (start + 4 >= end) return null
        val encoding = data[start].toInt() and 0xFF
        var pos = start + 1
        if (isV22) {
            if (pos + 3 >= end) return null
            val fmt = String(data, pos, 3, Charsets.ISO_8859_1)
            pos += 3
            if (fmt == "-->") return null
        } else {
            val mimeStart = pos
            while (pos < end && data[pos].toInt() != 0) pos++
            if (pos >= end) return null
            val mime = String(data, mimeStart, pos - mimeStart, Charsets.ISO_8859_1)
            pos++ // skip null
            if (mime == "-->") return null
        }
        if (pos >= end) return null
        val picType = data[pos].toInt() and 0xFF
        pos++
        val term = if (encoding == 1 || encoding == 2) 2 else 1
        while (pos + term <= end) {
            val isNull = if (term == 2) data[pos].toInt() == 0 && data[pos + 1].toInt() == 0 else data[pos].toInt() == 0
            if (isNull) {
                pos += term
                break
            }
            pos += term
        }
        if (pos >= end) return null
        val bytes = data.copyOfRange(pos, end)
        return if (bytes.isNotEmpty()) picType to bytes else null
    }

    private fun skipId3v2Offset(data: ByteArray): Int {
        if (data.size >= 10 && data[0] == 'I'.code.toByte() && data[1] == 'D'.code.toByte() && data[2] == '3'.code.toByte()) {
            val size = 10 + syncsafe(data, 6)
            return size.coerceIn(0, data.size)
        }
        return 0
    }

    private fun parseMp3FrameHeader(data: ByteArray, startOffset: Int): AudioHeaderInfo? {
        var pos = startOffset
        val limit = min(data.size - 4, startOffset + 16_384)
        while (pos <= limit) {
            val b0 = data[pos].toInt() and 0xFF
            val b1 = data[pos + 1].toInt() and 0xFF
            if (b0 == 0xFF && (b1 and 0xE0) == 0xE0) {
                val versionBits = (b1 ushr 3) and 0x03
                val layerBits = (b1 ushr 1) and 0x03
                val b2 = data[pos + 2].toInt() and 0xFF
                val bitrateIdx = (b2 ushr 4) and 0x0F
                val sampleIdx = (b2 ushr 2) and 0x03
                if (versionBits != 1 && layerBits == 1 && bitrateIdx in 1..14 && sampleIdx in 0..2) {
                    val sampleRate = when (versionBits) {
                        3 -> intArrayOf(44100, 48000, 32000)[sampleIdx] // MPEG1
                        2 -> intArrayOf(22050, 24000, 16000)[sampleIdx] // MPEG2
                        0 -> intArrayOf(11025, 12000, 8000)[sampleIdx]  // MPEG2.5
                        else -> 0
                    }
                    val bitrate = if (versionBits == 3) {
                        intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)[bitrateIdx]
                    } else {
                        intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0)[bitrateIdx]
                    }
                    if (sampleRate > 0 && bitrate > 0) {
                        return AudioHeaderInfo(
                            codec = "MP3",
                            bitrateKbps = bitrate,
                            sampleRateHz = sampleRate,
                        )
                    }
                }
            }
            pos++
        }
        return null
    }

    // ------------------------------------------------------------------ Ogg / WAV

    private fun parseOggHeader(
        data: ByteArray,
        contentLength: Long?,
        fallbackDurationMs: Long?,
    ): AudioHeaderInfo? {
        val textSample = String(data, 0, min(data.size, 512), Charsets.ISO_8859_1)
        if (textSample.contains("OpusHead")) {
            return AudioHeaderInfo(
                codec = "Opus",
                bitrateKbps = computeBitrate(contentLength, fallbackDurationMs),
                sampleRateHz = 48_000,
            )
        }
        val vorbisIdx = textSample.indexOf("\u0001vorbis")
        if (vorbisIdx >= 0 && vorbisIdx + 16 < data.size) {
            val sr = readInt32LE(data, vorbisIdx + 12)
            val nominalBr = readInt32LE(data, vorbisIdx + 20)
            return AudioHeaderInfo(
                codec = "Vorbis",
                bitrateKbps = (nominalBr / 1000).takeIf { it > 0 }
                    ?: computeBitrate(contentLength, fallbackDurationMs),
                sampleRateHz = sr.takeIf { it in 8000..192000 },
            )
        }
        return AudioHeaderInfo(
            codec = "OGG",
            bitrateKbps = computeBitrate(contentLength, fallbackDurationMs),
        )
    }

    private fun extractOggMetadataPicture(data: ByteArray): ByteArray? {
        val marker = "METADATA_BLOCK_PICTURE="
        val markerBytes = marker.toByteArray(Charsets.US_ASCII)
        val idx = findMagicOffset(data, markerBytes, caseInsensitive = true)
        if (idx < 0) return null
        val start = idx + markerBytes.size
        var end = start
        while (end < data.size) {
            val c = data[end].toInt() and 0xFF
            val validB64 = (c in 'A'.code..'Z'.code) || (c in 'a'.code..'z'.code) ||
                (c in '0'.code..'9'.code) || c == '+'.code || c == '/'.code || c == '='.code
            if (!validB64) break
            end++
        }
        if (end <= start) return null
        val b64 = String(data, start, end - start, Charsets.US_ASCII)
        val decoded = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return null
        return parseFlacPictureBlock(decoded)?.second
    }

    private fun parseWaveHeader(
        data: ByteArray,
        contentLength: Long?,
        fallbackDurationMs: Long?,
    ): AudioHeaderInfo? {
        var pos = 12
        while (pos + 8 <= data.size) {
            val chunkId = String(data, pos, 4, Charsets.US_ASCII)
            val chunkSize = readInt32LE(data, pos + 4)
            val bodyStart = pos + 8
            if (chunkId == "fmt " && bodyStart + 16 <= data.size) {
                val sampleRate = readInt32LE(data, bodyStart + 4)
                val byteRate = readInt32LE(data, bodyStart + 8)
                val bitsPerSample = ((data[bodyStart + 14].toInt() and 0xFF) or
                    ((data[bodyStart + 15].toInt() and 0xFF) shl 8))
                return AudioHeaderInfo(
                    codec = "WAV",
                    bitrateKbps = ((byteRate * 8) / 1000).takeIf { it > 0 }
                        ?: computeBitrate(contentLength, fallbackDurationMs),
                    sampleRateHz = sampleRate.takeIf { it > 0 },
                    bitDepth = bitsPerSample.takeIf { it in 8..64 },
                )
            }
            if (chunkSize <= 0) break
            pos = bodyStart + chunkSize + (chunkSize and 1)
        }
        return AudioHeaderInfo(codec = "WAV")
    }

    // ------------------------------------------------------------------ Helpers

    private fun openInputStream(context: Context, uri: Uri): InputStream? =
        if (uri.scheme == "file") {
            uri.path?.let { File(it) }?.takeIf { it.exists() }?.inputStream()
        } else {
            context.contentResolver.openInputStream(uri)
        }

    private fun queryFileSize(context: Context, uri: Uri): Long? {
        if (uri.scheme == "file") {
            return uri.path?.let { File(it).takeIf(File::exists)?.length() }
        }
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) {
                    val s = c.getLong(0)
                    if (s > 0L) return s
                }
            }
        }
        return runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                afd.length.takeIf { it > 0L }
            }
        }.getOrNull()
    }

    private fun extractBitDepth(format: MediaFormat): Int? {
        if (format.containsKey("bits-per-sample")) {
            format.getInteger("bits-per-sample").takeIf { it > 0 }?.let { return it }
        }
        if (Build.VERSION.SDK_INT >= 24 && format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
            return when (format.getInteger(MediaFormat.KEY_PCM_ENCODING)) {
                AudioFormat.ENCODING_PCM_8BIT -> 8
                AudioFormat.ENCODING_PCM_16BIT -> 16
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 32
                else -> null
            }
        }
        return null
    }

    internal fun formatMimeToCodec(mime: String): String? {
        val m = mime.lowercase().substringBefore(';').trim()
        return when {
            m.contains("flac") -> "FLAC"
            m == "audio/mpeg" || m == "audio/mp3" -> "MP3"
            m == "audio/mp4" || m == "audio/mp4a-latm" || m == "audio/aac" -> "AAC"
            m.contains("opus") -> "Opus"
            m.contains("vorbis") -> "Vorbis"
            m == "audio/ogg" || m == "application/ogg" -> "OGG"
            m == "audio/raw" || m.contains("wav") -> "WAV"
            m.contains("alac") -> "ALAC"
            m.contains("webm") -> "WebM"
            m.startsWith("audio/") -> m.removePrefix("audio/").uppercase()
            else -> null
        }
    }

    private fun codecFromExtension(uri: String): String? {
        val ext = uri.substringBefore('?').substringAfterLast('.', "").lowercase()
        return when (ext) {
            "flac" -> "FLAC"
            "mp3" -> "MP3"
            "m4a", "aac", "mp4" -> "AAC/M4A"
            "opus" -> "Opus"
            "ogg", "oga" -> "OGG"
            "wav" -> "WAV"
            "webm" -> "WebM"
            else -> null
        }
    }

    private fun computeBitrate(contentLength: Long?, durationMs: Long?): Int? {
        if (contentLength == null || contentLength <= 0L || durationMs == null || durationMs <= 0L) return null
        return ((contentLength * 8L) / durationMs).toInt().takeIf { it > 0 }
    }

    private fun findMagicOffset(
        data: ByteArray,
        magic: ByteArray,
        caseInsensitive: Boolean = false,
    ): Int {
        if (magic.isEmpty() || data.size < magic.size) return -1
        outer@ for (i in 0..(data.size - magic.size)) {
            for (j in magic.indices) {
                val a = data[i + j]
                val b = magic[j]
                if (caseInsensitive) {
                    if (a.toInt().toChar().lowercaseChar() != b.toInt().toChar().lowercaseChar()) continue@outer
                } else {
                    if (a != b) continue@outer
                }
            }
            return i
        }
        return -1
    }

    private fun readAtMost(stream: InputStream, maxBytes: Int): ByteArray = readExactOrLess(stream, maxBytes)

    private fun readExactOrLess(stream: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream(min(maxBytes, 16384))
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

    private fun syncsafe(data: ByteArray, offset: Int): Int {
        if (offset + 4 > data.size) return 0
        return ((data[offset].toInt() and 0x7F) shl 21) or
            ((data[offset + 1].toInt() and 0x7F) shl 14) or
            ((data[offset + 2].toInt() and 0x7F) shl 7) or
            (data[offset + 3].toInt() and 0x7F)
    }

    private fun readInt32BE(data: ByteArray, offset: Int): Int {
        if (offset + 4 > data.size) return 0
        return ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)
    }

    private fun readInt32LE(data: ByteArray, offset: Int): Int {
        if (offset + 4 > data.size) return 0
        return (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)
    }
}
