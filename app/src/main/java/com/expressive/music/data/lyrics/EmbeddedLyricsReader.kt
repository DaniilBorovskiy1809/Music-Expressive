package com.expressive.music.data.lyrics

import android.content.Context
import android.net.Uri
import java.io.ByteArrayInputStream

/**
 * Достаёт текст песни, вшитый в аудиофайл:
 * ID3v2.3/2.4 (USLT) и Vorbis-комментарии FLAC (LYRICS / UNSYNCEDLYRICS).
 * Работает офлайн и не трогает сеть.
 */
object EmbeddedLyricsReader {

    private const val MAX_BYTES = 2L * 1024 * 1024
    private val vorbisKeys = setOf(
        "lyrics", "unsyncedlyrics", "syncedlyrics", "synced lyrics", "lyrics-300", "words",
    )

    fun read(context: Context, uri: String): String? = runCatching {
        val parsed = Uri.parse(uri)
        context.contentResolver.openInputStream(parsed)?.use { stream ->
            val data = stream.readBytes()
            readFromBytes(data)
        }
    }.getOrNull()

    fun readFromBytes(data: ByteArray): String? {
        if (data.size < 16) return null
        val fromId3 = readId3(data)
        if (!fromId3.isNullOrBlank()) return fromId3.trim()
        return readFlac(data)
    }

    // ------------------------------------------------------------------ ID3v2

    private fun readId3(data: ByteArray): String? {
        if (data.size < 10) return null
        if (data[0] != 'I'.code.toByte() || data[1] != 'D'.code.toByte() || data[2] != '3'.code.toByte()) return null

        val major = data[3].toInt() and 0xFF
        val flags = data[4].toInt() and 0xFF
        val tagSize = syncsafe(data, 6)
        if (tagSize <= 0) return null

        val extendedHeaderSize = if ((flags and 0x40) != 0) {
            if (major == 4) syncsafe(data, 10) else readInt32(data, 10)
        } else 0

        var pos = 10 + extendedHeaderSize
        val end = minOf(10 + tagSize, data.size)

        while (pos + 10 <= end) {
            val frameId: String
            val frameSize: Int
            val headerSize: Int
            when (major) {
                2 -> {
                    if (pos + 6 > end) break
                    frameId = String(data, pos, 3, Charsets.ISO_8859_1)
                    frameSize = ((data[pos + 3].toInt() and 0xFF) shl 16) or
                        ((data[pos + 4].toInt() and 0xFF) shl 8) or
                        (data[pos + 5].toInt() and 0xFF)
                    headerSize = 6
                }
                4 -> {
                    frameId = String(data, pos, 4, Charsets.ISO_8859_1)
                    frameSize = syncsafe(data, pos + 4)
                    headerSize = 10
                }
                else -> {
                    frameId = String(data, pos, 4, Charsets.ISO_8859_1)
                    frameSize = readInt32(data, pos + 4)
                    headerSize = 10
                }
            }
            if (frameId.isBlank() || frameId[0] == '\u0000') break
            if (frameSize <= 0) break
            val bodyStart = pos + headerSize
            val bodyEnd = minOf(bodyStart + frameSize, data.size)
            if (bodyStart >= data.size) break

            val isLyricsFrame = frameId == "USLT" || frameId == "ULT" || frameId == "SYLT"
            if (isLyricsFrame) {
                val text = decodeLyricsFrame(data, bodyStart, bodyEnd, frameId == "SYLT")
                if (!text.isNullOrBlank()) return text.trim()
            }
            pos = bodyEnd
        }
        return null
    }

    private fun decodeLyricsFrame(data: ByteArray, start: Int, end: Int, synced: Boolean): String? {
        if (start >= end) return null
        val encodingByte = data[start].toInt() and 0xFF
        val charset = when (encodingByte) {
            0 -> Charsets.ISO_8859_1
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> Charsets.UTF_8
        }
        // USLT: byte + language(3) + description + text ; SYLT: byte + language(3) + description + [(time,text)]
        var pos = start + 1 + 3
        if (pos >= end) return null

        // пропускаем нуль-терминированное описание
        val terminator = if (encodingByte == 1 || encodingByte == 2) 2 else 1
        while (pos + terminator <= end) {
            val isTerminator = if (terminator == 2) {
                data[pos].toInt() == 0 && data[pos + 1].toInt() == 0
            } else {
                data[pos].toInt() == 0
            }
            if (isTerminator) {
                pos += terminator
                break
            }
            pos += if (terminator == 1) 1 else 2
        }
        if (pos >= end) return null

        if (!synced) {
            return String(data, pos, end - pos, charset)
        }

        // SYLT: собираем только текст (таймкоды приходят из LRC-файла/lrclib)
        val payload = String(data, pos, end - pos, charset)
        return payload
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    // ------------------------------------------------------------------- FLAC

    private fun readFlac(data: ByteArray): String? {
        if (data.size < 8) return null
        if (data[0] != 'f'.code.toByte() || data[1] != 'L'.code.toByte() ||
            data[2] != 'a'.code.toByte() || data[3] != 'C'.code.toByte()
        ) return null

        var pos = 4
        while (pos + 4 <= data.size) {
            val header = data[pos].toInt() and 0xFF
            val last = (header and 0x80) != 0
            val type = header and 0x7F
            val length = readInt32(data, pos + 1) and 0x7FFFFFFF
            val bodyStart = pos + 4
            val bodyEnd = minOf(bodyStart + length, data.size)
            if (length < 0 || bodyStart >= data.size) break

            if (type == 4) {
                return parseVorbisComments(data, bodyStart, bodyEnd)
            }
            pos = bodyEnd
            if (last) break
        }
        return null
    }

    private fun parseVorbisComments(data: ByteArray, start: Int, end: Int): String? {
        var pos = start
        if (pos + 4 > end) return null
        val vendorLength = readInt32LE(data, pos)
        pos += 4 + vendorLength
        if (pos + 4 > end) return null
        val count = readInt32LE(data, pos)
        pos += 4

        val collected = ArrayList<String>()
        repeat(count) {
            if (pos + 4 > end) return@repeat
            val len = readInt32LE(data, pos)
            pos += 4
            if (len < 0 || pos + len > end) return@repeat
            val comment = String(data, pos, len, Charsets.UTF_8)
            pos += len
            val eq = comment.indexOf('=')
            if (eq > 0) {
                val key = comment.substring(0, eq).lowercase()
                val value = comment.substring(eq + 1)
                if (key in vorbisKeys && value.isNotBlank()) collected += value
            }
        }
        return collected.maxByOrNull { it.length }
    }

    // --------------------------------------------------------------- helpers

    private fun syncsafe(data: ByteArray, offset: Int): Int {
        if (offset + 4 > data.size) return 0
        return ((data[offset].toInt() and 0x7F) shl 21) or
            ((data[offset + 1].toInt() and 0x7F) shl 14) or
            ((data[offset + 2].toInt() and 0x7F) shl 7) or
            (data[offset + 3].toInt() and 0x7F)
    }

    private fun readInt32(data: ByteArray, offset: Int): Int {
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
