package com.expressive.music.util

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Locale

/** Форматирование длительности: 3:45 / 1:02:03. */
fun formatDuration(ms: Long?): String {
    if (ms == null || ms <= 0) return "--:--"
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

fun formatSize(bytes: Long): String = when {
    bytes <= 0 -> "—"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f КБ", bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f МБ", bytes / (1024.0 * 1024))
    else -> String.format(Locale.US, "%.2f ГБ", bytes / (1024.0 * 1024 * 1024))
}

fun formatCount(value: Int): String = when {
    value < 1000 -> value.toString()
    value < 1_000_000 -> String.format(Locale.US, "%.1f тыс.", value / 1000.0)
    else -> String.format(Locale.US, "%.1f млн", value / 1_000_000.0)
}

/** Безопасно превращает любую строку в URL-компонент. */
fun encodeArg(value: String): String =
    java.net.URLEncoder.encode(value, "UTF-8")

fun decodeArg(value: String): String =
    java.net.URLDecoder.decode(value, "UTF-8")

fun looksLikeUrl(value: String): Boolean {
    val trimmed = value.trim()
    if (trimmed.isEmpty()) return false
    val lower = trimmed.lowercase()
    if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("www.")) return true
    return false
}

/** Хелперы для разбора JSON от внешних API. */
fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

fun JsonObject.int(key: String): Int? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

fun JsonObject.long(key: String): Long? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()

fun JsonObject.double(key: String): Double? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()

/** Значение может быть строкой или массивом строк (частый случай у archive.org). */
fun JsonObject.strList(key: String): List<String> = when (val value: JsonElement? = this[key]) {
    is JsonPrimitive -> listOfNotNull(value.contentOrNull?.takeIf { it.isNotBlank() })
    is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() } }
    else -> emptyList()
}

/** "123.4" / "00:03:45" / "215" -> миллисекунды. */
fun parseDurationToMs(raw: String?): Long? {
    if (raw.isNullOrBlank()) return null
    val cleaned = raw.trim()
    if (cleaned.contains(':')) {
        val parts = cleaned.split(':').mapNotNull { it.toDoubleOrNull() }
        if (parts.isEmpty()) return null
        var seconds = 0.0
        parts.forEach { seconds = seconds * 60 + it }
        return (seconds * 1000).toLong()
    }
    val asDouble = cleaned.toDoubleOrNull() ?: return null
    return (asDouble * 1000).toLong()
}
