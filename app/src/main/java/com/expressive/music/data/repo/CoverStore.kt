package com.expressive.music.data.repo

import android.content.Context
import com.expressive.music.data.db.CoverDao
import com.expressive.music.data.db.CoverEntity
import com.expressive.music.data.net.Http
import com.expressive.music.data.source.EclipsePluginManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Сохраняет обложки локально, чтобы альбомы и треки выглядели офлайн. */
class CoverStore(
    private val context: Context,
    private val coverDao: CoverDao,
) {
    private val coverDir: File
        get() = File(context.filesDir, "covers").apply { mkdirs() }

    suspend fun localPathFor(key: String): String? = coverDao.byKey(key)?.path?.takeIf { File(it).exists() }

    suspend fun all(): Map<String, String> =
        coverDao.all().mapNotNull { entity ->
            if (File(entity.path).exists()) entity.key to entity.path else null
        }.toMap()

    /** Скачивает обложку, кладёт в кэш и возвращает локальный путь. */
    suspend fun save(key: String, url: String): String? = withContext(Dispatchers.IO) {
        if (key.isBlank() || url.isBlank()) return@withContext null
        coverDao.byKey(key)?.path?.takeIf { File(it).exists() }?.let { return@withContext it }

        runCatching {
            val bytes = Http.bytes(
                url,
                headers = EclipsePluginManager.cachedImageHeaders(url),
            )
            if (bytes.isEmpty()) return@runCatching null
            val file = File(coverDir, "${Integer.toHexString(key.hashCode())}.jpg")
            file.writeBytes(bytes)
            coverDao.upsert(CoverEntity(key = key, path = file.absolutePath))
            file.absolutePath
        }.getOrNull()
    }

    suspend fun delete(key: String) = withContext(Dispatchers.IO) {
        coverDao.byKey(key)?.path?.let { runCatching { File(it).delete() } }
        coverDao.delete(key)
    }
}
