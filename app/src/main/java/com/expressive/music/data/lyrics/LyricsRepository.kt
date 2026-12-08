package com.expressive.music.data.lyrics

import android.content.Context
import com.expressive.music.data.db.LyricsDao
import com.expressive.music.data.db.LyricsEntity
import com.expressive.music.data.model.Lyrics
import com.expressive.music.data.model.Track
import com.expressive.music.data.repo.PreferencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

enum class LyricsSource(val id: String, val label: String) {
    LRCLIB("lrclib", "LRCLIB + lyrics.ovh"),
    YANDEX("yandex", "Яндекс Музыка"),
    ;

    companion object {
        val allIds: Set<String> = entries.map { it.id }.toSet()
    }
}

/**
 * Тексты песен: кэш в базе + встроенные теги файлов + lrclib.net,
 * плюс локальная копия в .lrc, чтобы она была доступна офлайн.
 */
class LyricsRepository(
    private val context: Context,
    private val lyricsDao: LyricsDao,
    private val preferences: PreferencesRepository,
) {

    private val lyricsDir: File
        get() = File(context.filesDir, "lyrics").apply { mkdirs() }

    suspend fun get(track: Track, force: Boolean = false): Lyrics = withContext(Dispatchers.IO) {
        val key = track.lyricsKey
        if (!force) {
            val cached = lyricsDao.get(key)
            val cachedLyrics = cached?.toLyrics()
            if (cachedLyrics != null) return@withContext cachedLyrics
        }

        // 1) встроенные в файл тексты — работает офлайн
        if (track.isLocal) {
            val embedded = EmbeddedLyricsReader.read(context, track.playbackUri)
            if (!embedded.isNullOrBlank()) {
                val lyrics = fromEmbedded(embedded)
                store(key, lyrics)
                return@withContext lyrics
            }
        }

        // 2) локальный .lrc-файл
        localFile(key)?.takeIf { it.exists() && it.length() > 0 }?.let { file ->
            runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }?.let { text ->
                val lyrics = fromEmbedded(text)
                store(key, lyrics, persistFile = false)
                return@withContext lyrics
            }
        }

        // 3) внешние источники текстов в выбранном порядке.
        val enabled = preferences.lyricsSourcesOnce()
        val order = buildList {
            if (track.sourceId == "yandex") add(LyricsSource.YANDEX)
            add(LyricsSource.LRCLIB)
            if (track.sourceId != "yandex") add(LyricsSource.YANDEX)
        }.filter { it.id in enabled }

        for (source in order) {
            val remote = withTimeoutOrNull(9_000L) {
                when (source) {
                    LyricsSource.LRCLIB -> LrclibApi.fetch(track)
                    LyricsSource.YANDEX -> YandexLyricsApi.fetch(track)
                }
            }
            if (remote != null && remote.text.isNotBlank()) {
                store(key, remote)
                return@withContext remote
            }
        }

        return@withContext Lyrics.EMPTY
    }

    /** Сохраняет текст отдельным .lrc-файлом на устройстве. */
    suspend fun saveLocalCopy(track: Track, lyrics: Lyrics): File? = withContext(Dispatchers.IO) {
        if (lyrics.text.isBlank()) return@withContext null
        val file = localFile(track.lyricsKey) ?: return@withContext null
        runCatching {
            val content = if (lyrics.isSynced) LrcParser.toLrc(lyrics.synced) else lyrics.text
            file.writeText(content)
            file
        }.getOrNull()
    }

    suspend fun clear(key: String) = withContext(Dispatchers.IO) {
        lyricsDao.delete(key)
        localFile(key)?.delete()
    }

    private suspend fun store(key: String, lyrics: Lyrics, persistFile: Boolean = true) {
        lyricsDao.upsert(
            LyricsEntity(
                key = key,
                plain = lyrics.plain,
                synced = if (lyrics.isSynced) LrcParser.toLrc(lyrics.synced) else null,
                source = lyrics.source,
            )
        )
        if (persistFile && lyrics.text.isNotBlank()) {
            runCatching {
                val file = localFile(key) ?: return@runCatching
                file.writeText(if (lyrics.isSynced) LrcParser.toLrc(lyrics.synced) else lyrics.text)
            }
        }
    }

    private fun fromEmbedded(text: String): Lyrics {
        val synced = LrcParser.parse(text)
        return if (synced.isNotEmpty()) {
            Lyrics(plain = synced.joinToString("\n") { it.text }, synced = synced, source = "file")
        } else {
            Lyrics(plain = text.trim(), synced = emptyList(), source = "file")
        }
    }

    private fun localFile(key: String): File? {
        if (key.isBlank()) return null
        val safe = key.replace(Regex("[^\\p{L}\\p{N}]+"), "_").take(64).trim('_')
        if (safe.isBlank()) return null
        val suffix = Integer.toHexString(key.hashCode())
        return File(lyricsDir, "${safe}_$suffix.lrc")
    }

    private fun LyricsEntity.toLyrics(): Lyrics? {
        val plainText = plain
        val syncedLines = synced?.let { LrcParser.parse(it) }.orEmpty()
        if (plainText.isNullOrBlank() && syncedLines.isEmpty()) return null
        return Lyrics(plain = plainText, synced = syncedLines, source = source)
    }
}
