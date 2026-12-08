package com.expressive.music.data.source

import com.expressive.music.data.model.Album
import com.expressive.music.data.model.SearchGroup
import com.expressive.music.data.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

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

    /**
     * Поиск альбомов/релизов. Для источников без настоящих альбомов
     * (YouTube Music, SoundCloud) в качестве релиза выступает плейлист/сет.
     */
    suspend fun searchAlbums(query: String, limit: Int = 12): List<Album> = emptyList()

    /** Треки альбома по ключу вида `sourceId|opaqueId`. */
    suspend fun albumTracks(albumKey: String): List<Track> = emptyList()

    /** Источник доступен прямо сейчас (например, локальные файлы без разрешения). */
    val isAvailable: Boolean get() = true
}

/**
 * Агрегатор: опрашивает все источники параллельно и собирает результаты в один список.
 * Ошибка одного источника не ломает поиск по остальным.
 */
class SourceRegistry(private val sources: List<MusicSource>) {

    val all: List<MusicSource> get() = sources

    /** Альбомы, уже найденные в поиске — чтобы экран альбома не терял обложку и год. */
    private val albumCache = ConcurrentHashMap<String, Album>()

    fun byId(id: String): MusicSource? = sources.firstOrNull { it.id == id }

    fun knownAlbum(key: String): Album? = albumCache[key]

    suspend fun searchAlbums(
        query: String,
        sourceId: String? = null,
        limit: Int = 12,
        timeoutMs: Long = 20_000,
    ): List<Album> {
        val targets = sources.filter { it.isAvailable && (sourceId == null || sourceId == it.id) }
        if (query.isBlank() || targets.isEmpty()) return emptyList()

        val found = coroutineScope {
            targets.map { source ->
                async {
                    val albums = withTimeoutOrNull(timeoutMs) {
                        try {
                            source.searchAlbums(query, limit)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }.orEmpty()
                    currentCoroutineContext().ensureActive()
                    albums
                }
            }.awaitAll().flatten()
        }

        found.forEach { albumCache[it.key] = it }
        return found
            .distinctBy { it.key }
            .sortedWith(
                compareByDescending<Album> { albumScore(it, query) }
                    .thenBy { it.title.lowercase() },
            )
            .take(limit)
    }

    suspend fun albumTracks(albumKey: String, timeoutMs: Long = 30_000): List<Track> {
        if (albumKey.isBlank()) return emptyList()
        val sourceId = albumKey.substringBefore('|')
        val source = byId(sourceId) ?: return emptyList()
        return withTimeoutOrNull(timeoutMs) {
            runCatching { source.albumTracks(albumKey) }.getOrDefault(emptyList())
        }.orEmpty()
    }

    private fun albumScore(album: Album, query: String): Int {
        val q = query.trim().lowercase()
        if (q.isBlank()) return 0
        val title = album.title.lowercase()
        val artist = album.artist.lowercase()
        var score = 0
        if (title == q) score += 120
        if (artist == q) score += 80
        if (title.startsWith(q)) score += 45
        if (title.contains(q)) score += 30
        if (artist.contains(q)) score += 20
        if (q.split(' ').all { it.isBlank() || title.contains(it) || artist.contains(it) }) score += 15
        return score
    }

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
                        try {
                            source.search(query, limit)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            emptyList()
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    val ranked = tracks?.let { found ->
                        runCatching { TrackRanker.rank(found, query, limit) }
                            .getOrDefault(found.take(limit))
                    } ?: emptyList()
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
                    val best = runCatching {
                        TrackRanker.rank(
                            groups.flatMap { it.tracks }
                                .distinctBy { "${it.artist.lowercase()}:${it.title.lowercase()}" },
                            query,
                            limit = 10,
                        )
                    }.getOrDefault(emptyList())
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
