package com.expressive.music.data.source

import android.os.SystemClock
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.SearchGroup
import com.expressive.music.data.model.Track
import com.expressive.music.data.model.TrackKeys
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

    /** Поиск исполнителей/артистов. */
    suspend fun searchArtists(query: String, limit: Int = 10): List<Artist> = emptyList()

    /** Источник доступен прямо сейчас (например, локальные файлы без разрешения). */
    val isAvailable: Boolean get() = true
}

/**
 * Агрегатор: опрашивает все источники параллельно и собирает результаты в один список.
 * Ошибка одного источника не ломает поиск по остальным.
 */
class SourceRegistry(
    private val baseSources: List<MusicSource>,
    private val dynamicSources: () -> List<MusicSource> = { emptyList() },
    private val disabledSourceIds: () -> Set<String> = { emptySet() },
) {

    val all: List<MusicSource> get() = baseSources + dynamicSources()

    fun isEnabled(source: MusicSource): Boolean =
        source.isAvailable && source.id !in disabledSourceIds()

    val enabled: List<MusicSource> get() = all.filter(::isEnabled)

    /** Альбомы, уже найденные в поиске — чтобы экран альбома не терял обложку и год. */
    private val albumCache = ConcurrentHashMap<String, Album>()

    fun byId(id: String): MusicSource? = all.firstOrNull { it.id == id }

    fun knownAlbum(key: String): Album? = albumCache[key]

    suspend fun searchAlbums(
        query: String,
        sourceId: String? = null,
        limit: Int = 12,
        timeoutMs: Long = 20_000,
    ): List<Album> {
        val targets = all.filter { isEnabled(it) && (sourceId == null || sourceId == it.id) }
        if (query.isBlank() || targets.isEmpty()) return emptyList()

        val found = coroutineScope {
            targets.map { source ->
                async {
                    val started = SystemClock.elapsedRealtime()
                    var failure: Exception? = null
                    val albums = withTimeoutOrNull(timeoutMs) {
                        try {
                            source.searchAlbums(query, limit)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            failure = e
                            emptyList()
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    val elapsed = SystemClock.elapsedRealtime() - started
                    val status = when {
                        albums == null -> "timeout"
                        failure != null -> "error"
                        albums.isEmpty() -> "empty"
                        else -> "ok"
                    }
                    SearchDiagnostics.record(
                        sourceId = source.id,
                        sourceTitle = source.title,
                        stage = "albums",
                        status = status,
                        elapsedMs = elapsed,
                        resultCount = albums?.size ?: 0,
                        message = failure?.let(SearchDiagnostics::errorText),
                    )
                    albums.orEmpty()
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

    suspend fun searchArtists(
        query: String,
        sourceId: String? = null,
        limit: Int = 10,
        timeoutMs: Long = 15_000,
    ): List<Artist> {
        val targets = all.filter { isEnabled(it) && (sourceId == null || sourceId == it.id) }
        if (query.isBlank() || targets.isEmpty()) return emptyList()

        val found = coroutineScope {
            targets.map { source ->
                async {
                    val started = SystemClock.elapsedRealtime()
                    var failure: Exception? = null
                    val artists = withTimeoutOrNull(timeoutMs) {
                        try {
                            source.searchArtists(query, limit)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            failure = e
                            emptyList()
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    val elapsed = SystemClock.elapsedRealtime() - started
                    val status = when {
                        artists == null -> "timeout"
                        failure != null -> "error"
                        artists.isEmpty() -> "empty"
                        else -> "ok"
                    }
                    SearchDiagnostics.record(
                        sourceId = source.id,
                        sourceTitle = source.title,
                        stage = "artists",
                        status = status,
                        elapsedMs = elapsed,
                        resultCount = artists?.size ?: 0,
                        message = failure?.let(SearchDiagnostics::errorText),
                    )
                    artists.orEmpty()
                }
            }.awaitAll().flatten()
        }

        val merged = LinkedHashMap<String, Artist>()
        found.forEach { artist ->
            val key = TrackKeys.normalize(artist.name)
            if (key.isBlank()) return@forEach
            val previous = merged[key]
            if (previous == null) {
                merged[key] = artist
            } else {
                val sourcesJoined = listOf(previous.sourceName, artist.sourceName)
                    .flatMap { it.split(" · ") }
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(" · ")
                merged[key] = previous.copy(
                    trackCount = maxOf(previous.trackCount, artist.trackCount),
                    artworkUri = previous.artworkUri ?: artist.artworkUri,
                    sourceName = sourcesJoined,
                )
            }
        }

        return merged.values
            .sortedWith(
                compareByDescending<Artist> { artistScore(it, query) }
                    .thenBy { it.name.lowercase() },
            )
            .take(limit)
    }

    private fun artistScore(artist: Artist, query: String): Int {
        val q = query.trim().lowercase()
        if (q.isBlank()) return 0
        val name = artist.name.lowercase()
        var score = 0
        if (name == q) score += 160
        if (name.startsWith(q)) score += 70
        if (name.contains(q)) score += 45
        if (q.split(' ').all { it.isBlank() || name.contains(it) }) score += 20
        score += artist.trackCount.coerceAtMost(50)
        return score
    }

    suspend fun albumTracks(albumKey: String, timeoutMs: Long = 30_000): List<Track> {
        if (albumKey.isBlank()) return emptyList()
        val sourceId = albumKey.substringBefore('|')
        val source = byId(sourceId)?.takeIf(::isEnabled) ?: return emptyList()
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
        val targets = all.filter { isEnabled(it) && (sourceId == null || sourceId == it.id) }
        if (query.isBlank() || targets.isEmpty()) return emptyList()

        return coroutineScope {
            targets.map { source ->
                async {
                    val started = SystemClock.elapsedRealtime()
                    var failure: Exception? = null
                    val tracks = withTimeoutOrNull(timeoutMs) {
                        try {
                            source.search(query, limit)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            failure = e
                            emptyList()
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    val elapsed = SystemClock.elapsedRealtime() - started
                    val status = when {
                        tracks == null -> "timeout"
                        failure != null -> "error"
                        tracks.isEmpty() -> "empty"
                        else -> "ok"
                    }
                    SearchDiagnostics.record(
                        sourceId = source.id,
                        sourceTitle = source.title,
                        stage = "tracks",
                        status = status,
                        elapsedMs = elapsed,
                        resultCount = tracks?.size ?: 0,
                        message = failure?.let(SearchDiagnostics::errorText)
                            ?: if (tracks == null) "нет ответа за ${timeoutMs} мс" else null,
                    )
                    val ranked = tracks?.let { found ->
                        runCatching { TrackRanker.rank(found, query, limit) }
                            .getOrDefault(found.take(limit))
                    } ?: emptyList()
                    SearchGroup(
                        sourceId = source.id,
                        sourceTitle = source.title,
                        tracks = ranked,
                        error = when {
                            failure != null -> failure?.message ?: "Ошибка источника"
                            tracks == null -> "timeout"
                            else -> null
                        },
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
        all.filter(::isEnabled)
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
