package com.expressive.music.data.source

import com.expressive.music.data.model.SearchGroup
import com.expressive.music.data.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Источник музыки. Всё, что умеет искать и отдавать поток воспроизведения,
 * подключается через этот интерфейс и автоматически попадает в общий поиск.
 */
interface MusicSource {
    val id: String
    val title: String

    /** Общий поиск по названию / исполнителю. */
    suspend fun search(query: String, limit: Int = 25): List<Track>

    /** Разбор конкретной ссылки (страница, плейлист, поток, RSS). */
    suspend fun resolveUrl(url: String): List<Track> = emptyList()

    /** Источник доступен прямо сейчас (например, локальные файлы без разрешения). */
    val isAvailable: Boolean get() = true
}

/**
 * Агрегатор: опрашивает все источники параллельно и собирает результаты в один список.
 * Ошибка одного источника не ломает поиск по остальным.
 */
class SourceRegistry(private val sources: List<MusicSource>) {

    val all: List<MusicSource> get() = sources

    fun byId(id: String): MusicSource? = sources.firstOrNull { it.id == id }

    suspend fun search(
        query: String,
        sourceId: String? = null,
        limit: Int = 25,
        timeoutMs: Long = 20_000,
    ): List<SearchGroup> {
        val targets = sources.filter { it.isAvailable && (sourceId == null || sourceId == it.id) }
        if (query.isBlank() || targets.isEmpty()) return emptyList()

        return coroutineScope {
            targets.map { source ->
                async {
                    val tracks = withTimeoutOrNull(timeoutMs) {
                        runCatching { source.search(query, limit) }.getOrDefault(emptyList())
                    }
                    val ranked = tracks?.let { TrackRanker.rank(it, query, limit) } ?: emptyList()
                    SearchGroup(
                        sourceId = source.id,
                        sourceTitle = source.title,
                        tracks = ranked,
                        error = if (tracks == null) "timeout" else null,
                    )
                }
            }.awaitAll().filterNot { it.isEmpty }.let { groups ->
                if (sourceId != null || groups.size <= 1) {
                    groups
                } else {
                    val best = TrackRanker.rank(
                        groups.flatMap { it.tracks }.distinctBy { "${it.artist.lowercase()}:${it.title.lowercase()}" },
                        query,
                        limit = 10,
                    )
                    if (best.isEmpty()) groups
                    else listOf(SearchGroup("best", "Лучшее совпадение", best)) + groups
                }
            }
        }
    }

    /** Разбор ссылки всеми источниками, которые умеют это делать. */
    suspend fun resolveUrl(url: String, timeoutMs: Long = 30_000): List<SearchGroup> = coroutineScope {
        sources.filter { it.isAvailable }
            .map { source ->
                async {
                    try {
                        val tracks = withTimeoutOrNull(timeoutMs) { source.resolveUrl(url) }.orEmpty()
                        if (tracks.isEmpty()) null
                        else SearchGroup(source.id, source.title, tracks)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            .awaitAll()
            .filterNotNull()
    }
}
