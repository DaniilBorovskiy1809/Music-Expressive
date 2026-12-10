package com.expressive.music.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.core.content.FileProvider
import com.expressive.music.data.db.DownloadEntity
import com.expressive.music.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class ShareableAudio(
    val title: String,
    val artist: String,
    val localUri: String,
)

/**
 * Отправка одного или нескольких аудиофайлов из медиатеки через системный ShareSheet.
 * Поддерживает MediaStore `content://`, SAF-документы и приватные `file://` загрузки.
 */
object FileShare {

    fun localUriFor(track: Track, downloadRow: DownloadEntity?): String? {
        if (downloadRow?.status == DownloadEntity.STATUS_DONE && !downloadRow.localUri.isNullOrBlank()) {
            return downloadRow.localUri
        }
        val uri = track.playbackUri
        if (track.isLocal && (uri.startsWith("file:") || uri.startsWith("content:"))) {
            return uri
        }
        return null
    }

    suspend fun shareTracks(context: Context, entries: List<ShareableAudio>) {
        if (entries.isEmpty()) {
            Toast.makeText(context, "Нет локальных файлов для отправки", Toast.LENGTH_SHORT).show()
            return
        }

        val prepared = withContext(Dispatchers.IO) {
            cleanOldSharedCache(context)
            entries.mapNotNull { entry -> prepareShareUri(context, entry) }
        }

        if (prepared.isEmpty()) {
            Toast.makeText(context, "Не удалось подготовить файлы к отправке", Toast.LENGTH_SHORT).show()
            return
        }

        val uris = ArrayList(prepared.map { it.first })
        val mimes = prepared.map { it.second }.distinct()
        val mimeType = if (mimes.size == 1) mimes.first() else "audio/*"

        val clipData = ClipData.newRawUri("Аудио", uris.first()).apply {
            for (i in 1 until uris.size) {
                addItem(ClipData.Item(uris[i]))
            }
        }

        val sendIntent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uris.first())
                val first = entries.first()
                val label = listOf(first.artist, first.title).filter { it.isNotBlank() }.joinToString(" — ")
                if (label.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, label)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "audio/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
        }.apply {
            this.clipData = clipData
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooser = Intent.createChooser(
            sendIntent,
            if (uris.size == 1) "Отправить аудиофайл" else "Отправить файлы (${uris.size})",
        ).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(chooser) }.onFailure {
            Toast.makeText(context, "Не найдено приложение для отправки", Toast.LENGTH_SHORT).show()
        }
    }

    private fun prepareShareUri(context: Context, entry: ShareableAudio): Pair<Uri, String>? {
        val parsed = runCatching { Uri.parse(entry.localUri) }.getOrNull() ?: return null
        val authority = "${context.packageName}.fileprovider"

        if (parsed.scheme == "file") {
            val file = parsed.path?.let(::File)?.takeIf { it.exists() } ?: return null
            val mime = guessMime(file.name)
            val contentUri = runCatching {
                FileProvider.getUriForFile(context, authority, file)
            }.getOrNull() ?: copyToSharedCache(context, parsed, file.name, authority) ?: return null
            return contentUri to mime
        }

        if (parsed.scheme == "content") {
            val mime = context.contentResolver.getType(parsed)?.takeIf { it.startsWith("audio/") }
                ?: guessMime(queryDisplayName(context, parsed) ?: entry.title)
            // Сторонние приложения часто не получают доступ к SAF tree URI напрямую —
            // для documents-провайдера делаем безопасную временную копию через FileProvider.
            if (parsed.authority?.contains("documents") == true) {
                val displayName = queryDisplayName(context, parsed)
                    ?: "${sanitize(entry.title)}.${extForMime(mime)}"
                val cachedUri = copyToSharedCache(context, parsed, displayName, authority)
                if (cachedUri != null) return cachedUri to mime
            }
            return parsed to mime
        }

        return null
    }

    private fun copyToSharedCache(
        context: Context,
        source: Uri,
        fileName: String,
        authority: String,
    ): Uri? = runCatching {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val safeName = sanitize(fileName.substringBeforeLast('.')) + "." +
            fileName.substringAfterLast('.', "mp3").ifBlank { "mp3" }
        var outFile = File(dir, safeName)
        var idx = 1
        while (outFile.exists()) {
            val base = safeName.substringBeforeLast('.')
            val ext = safeName.substringAfterLast('.')
            outFile = File(dir, "${base}_$idx.$ext")
            idx++
        }
        val input = if (source.scheme == "file") {
            source.path?.let(::File)?.inputStream()
        } else {
            context.contentResolver.openInputStream(source)
        } ?: return null
        input.use { src ->
            outFile.outputStream().use { dst -> src.copyTo(dst) }
        }
        FileProvider.getUriForFile(context, authority, outFile)
    }.getOrNull()

    private fun cleanOldSharedCache(context: Context) {
        val dir = File(context.cacheDir, "shared")
        if (!dir.exists()) return
        val cutoff = System.currentTimeMillis() - 60 * 60 * 1000L
        dir.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) runCatching { file.delete() }
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
            }
    }.getOrNull()

    private fun sanitize(name: String): String =
        name.replace(Regex("""[\\/:*?"<>|]+"""), "_").trim().take(80).ifBlank { "audio" }

    private fun guessMime(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "flac" -> "audio/flac"
        "mp3" -> "audio/mpeg"
        "m4a", "aac", "mp4" -> "audio/mp4"
        "ogg", "oga" -> "audio/ogg"
        "opus" -> "audio/opus"
        "wav" -> "audio/wav"
        "webm" -> "audio/webm"
        else -> "audio/*"
    }

    private fun extForMime(mime: String): String = when (mime.lowercase()) {
        "audio/flac" -> "flac"
        "audio/mpeg" -> "mp3"
        "audio/mp4", "audio/aac" -> "m4a"
        "audio/ogg" -> "ogg"
        "audio/opus" -> "opus"
        "audio/wav" -> "wav"
        else -> "mp3"
    }
}
