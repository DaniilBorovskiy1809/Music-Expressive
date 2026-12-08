package com.expressive.music.data.source

import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * SoundCloud: полноценный поиск по трекам, исполнителям и плейлистам/сетам.
 *
 * NewPipe остаётся основным «тяжёлым» извлекателем потока, но поиск идёт
 * параллельно через NewPipe и прямой api-v2.soundcloud.com. Это важно:
 * после изменений SoundCloud один из путей может вернуть пустую выдачу,
 * и раньше приложение показывало «ничего не найдено».
 */
class SoundCloudSource : MusicSource {

    override val id: String = "soundcloud"
    override val title: String = "SoundCloud"

    override suspend fun search(query: String, limit: Int): List<Track> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()

        val (direct, newPipe) = coroutineScope {
            val directTask = async {
                attempt("api-v2-tracks") { directSearchTracks(query, limit) }
            }
            val newPipeTask = async {
                attempt("newpipe-tracks") { NewPipeBridge.searchSoundCloud(query, limit) }
            }
            directTask.await() to newPipeTask.await()
        }

        (direct + newPipe)
            .distinctBy { it.playbackUri }
            .take(limit)
    }

    override suspend fun searchArtists(query: String, limit: Int): List<Artist> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()

            val (direct, newPipe) = coroutineScope {
                val directTask = async {
                    attempt("api-v2-artists") { directSearchArtists(query, limit) }
                }
                val newPipeTask = async {
                    attempt("newpipe-artists") { NewPipeBridge.searchSoundCloudArtists(query, limit) }
                }
                directTask.await() to newPipeTask.await()
            }

            (direct + newPipe)
                .distinctBy { it.name.lowercase().trim() }
                .take(limit)
        }

    override suspend fun searchAlbums(query: String, limit: Int): List<Album> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()

            val (direct, newPipe) = coroutineScope {
                val directTask = async {
                    attempt("api-v2-playlists") { directSearchAlbums(query, limit) }
                }
                val newPipeTask = async {
                    attempt("newpipe-playlists") { NewPipeBridge.searchAlbums(id, query, limit) }
                }
                directTask.await() to newPipeTask.await()
            }

            (direct + newPipe)
                .distinctBy { it.key }
                .take(limit)
        }

    override suspend fun albumTracks(albumKey: String): List<Track> = withContext(Dispatchers.IO) {
        val opaque = albumKey.substringAfter('|', "").trim()
        if (opaque.isBlank()) return@withContext emptyList()

        // Сначала пробуем NewPipe: он умеет доставать больше метаданных.
        val newPipe = attempt("playlist-newpipe", timeoutMs = 10_000L) {
            NewPipeBridge.playlistTracks(id, opaque)
        }
        if (newPipe.isNotEmpty()) return@withContext newPipe

        // Затем прямой API: /resolve для ссылки или /playlists/{id}.
        attempt("playlist-api-v2", timeoutMs = 10_000L) {
            when {
                opaque.startsWith("id:") -> directPlaylistById(opaque.removePrefix("id:"))
                opaque.startsWith("http", ignoreCase = true) -> directResolvePlaylist(opaque)
                opaque.all { it.isDigit() } -> directPlaylistById(opaque)
                else -> emptyList()
            }
        }
    }

    override suspend fun resolveUrl(url: String): List<Track> {
        if (!url.contains("soundcloud.com/", ignoreCase = true)) return emptyList()
        val resolved = NewPipeBridge.resolvePlayableUrl(NewPipeBridge.PREFIX_SOUNDCLOUD + url) ?: return emptyList()
        return listOf(
            Track(
                id = "sc:${url.hashCode().toUInt()}",
                title = url.substringAfterLast('/').replace('-', ' ').ifBlank { "SoundCloud трек" },
                artist = "SoundCloud",
                playbackUri = resolved,
                sourceId = id,
                sourceName = title,
            ),
        )
    }

    // ------------------------------------------------------------- direct API

    private suspend fun directSearchTracks(query: String, limit: Int): List<Track> {
        val items = directCollection("search/tracks", query, limit)
        return items.mapNotNull(::parseDirectTrack)
    }

    private suspend fun directSearchArtists(query: String, limit: Int): List<Artist> {
        val items = directCollection("search/users", query, limit)
        return items.mapNotNull { item ->
            val name = item.str("username")?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val avatar = item.str("avatar_url")
                ?.replace("-large.", "-t500x500.")
            Artist(
                name = name,
                trackCount = item.long("track_count")?.toInt() ?: 0,
                artworkUri = avatar,
                sourceId = id,
                sourceName = title,
            )
        }
    }

    private suspend fun directSearchAlbums(query: String, limit: Int): List<Album> {
        // В разных инстансах SoundCloud путь называется playlists или sets.
        var lastError: Throwable? = null
        for (path in listOf("search/playlists", "search/sets")) {
            try {
                val items = directCollection(path, query, limit)
                val albums = items.mapNotNull(::parseDirectAlbum)
                if (albums.isNotEmpty()) return albums
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                lastError = error
            }
        }
        if (lastError != null) throw lastError
        return emptyList()
    }

    private suspend fun directPlaylistById(playlistId: String): List<Track> {
        val clientId = soundCloudClientId() ?: return emptyList()
        val url = "https://api-v2.soundcloud.com/playlists/$playlistId".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("client_id", clientId)
            ?.build()
            ?.toString()
            ?: return emptyList()
        val body = apiBody(url)
        val root = Http.json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
        return parsePlaylistTracks(root, "id:$playlistId")
    }

    private suspend fun directResolvePlaylist(permalink: String): List<Track> {
        val clientId = soundCloudClientId() ?: return emptyList()
        val url = "https://api-v2.soundcloud.com/resolve".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("url", permalink)
            ?.addQueryParameter("client_id", clientId)
            ?.build()
            ?.toString()
            ?: return emptyList()
        val body = apiBody(url)
        val root = Http.json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
        if (root["tracks"] is JsonArray) {
            return parsePlaylistTracks(root, permalink)
        }
        return listOfNotNull(parseDirectTrack(root))
    }

    private fun parsePlaylistTracks(root: JsonObject, albumKey: String): List<Track> {
        val tracksNode = root["tracks"] as? JsonArray ?: return emptyList()
        val albumTitle = root.str("title")?.trim().orEmpty()
        val playlistArtwork = root.str("artwork_url")
            ?.replace("-large.", "-t500x500.")
        val playlistYear = root.str("created_at")?.take(4)?.toIntOrNull()

        return tracksNode.filterIsInstance<JsonObject>()
            .mapIndexedNotNull { index, item ->
                val track = parseDirectTrack(item) ?: return@mapIndexedNotNull null
                track.copy(
                    album = albumTitle.takeIf { it.isNotBlank() },
                    albumKey = albumKey,
                    artworkUri = track.artworkUri ?: playlistArtwork,
                    trackNumber = index + 1,
                    year = playlistYear?.toString(),
                )
            }
    }

    private suspend fun directCollection(path: String, query: String, limit: Int): List<JsonObject> {
        val clientId = soundCloudClientId() ?: return emptyList()
        val url = "https://api-v2.soundcloud.com/$path".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("q", query)
            ?.addQueryParameter("client_id", clientId)
            ?.addQueryParameter("limit", limit.coerceIn(1, 50).toString())
            ?.addQueryParameter("linked_partitioning", "true")
            ?.addQueryParameter("app_locale", "ru")
            ?.build()
            ?.toString()
            ?: return emptyList()

        val root = Http.json.parseToJsonElement(apiBody(url)) as? JsonObject ?: return emptyList()
        val items = root["collection"] as? JsonArray ?: return emptyList()
        return items.filterIsInstance<JsonObject>()
    }

    private suspend fun apiBody(url: String): String = Http.bodyString(
        url,
        mapOf(
            "User-Agent" to Http.BROWSER_USER_AGENT,
            "Accept" to "application/json",
        ),
    )

    private fun parseDirectTrack(item: JsonObject): Track? {
        val numericId = item.long("id") ?: return null
        val trackTitle = item.str("title")?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (item.bool("streamable") == false) return null
        val permalink = item.str("permalink_url")?.takeIf { it.isNotBlank() } ?: return null
        val user = item["user"] as? JsonObject
        val artist = user?.str("username")?.trim()?.takeIf { it.isNotBlank() } ?: "SoundCloud"
        val artwork = item.str("artwork_url")?.replace("-large.", "-t500x500.")
            ?: user?.str("avatar_url")?.replace("-large.", "-t500x500.")
        return Track(
            id = "sc:$numericId",
            title = trackTitle,
            artist = artist,
            durationMs = item.long("duration"),
            artworkUri = artwork,
            playbackUri = NewPipeBridge.PREFIX_SOUNDCLOUD + permalink,
            sourceId = id,
            sourceName = title,
        )
    }

    private fun parseDirectAlbum(item: JsonObject): Album? {
        val playlistId = item.long("id") ?: return null
        val albumTitle = item.str("title")?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val permalink = item.str("permalink_url")?.takeIf { it.isNotBlank() }
        val user = item["user"] as? JsonObject
        val artist = user?.str("username")?.trim()?.takeIf { it.isNotBlank() } ?: "SoundCloud"
        val tracks = item["tracks"] as? JsonArray
        val firstArtwork = tracks
            ?.filterIsInstance<JsonObject>()
            ?.firstNotNullOfOrNull { it.str("artwork_url") }
        val artwork = item.str("artwork_url")?.replace("-large.", "-t500x500.")
            ?: firstArtwork?.replace("-large.", "-t500x500.")
        return Album(
            key = "soundcloud|${permalink ?: "id:$playlistId"}",
            title = albumTitle,
            artist = artist,
            artworkUri = artwork,
            trackCount = item.long("track_count")?.toInt()
                ?: tracks?.size
                ?: 0,
            year = null,
            sourceId = id,
            sourceName = title,
        )
    }

    private suspend fun soundCloudClientId(): String? {
        val now = System.currentTimeMillis()
        cachedClientId?.let { (id, savedAt) ->
            if (now - savedAt < CLIENT_ID_TTL_MS) return id
        }

        val html = Http.bodyString(
            "https://soundcloud.com/",
            mapOf(
                "User-Agent" to Http.BROWSER_USER_AGENT,
                "Accept-Language" to "ru,en;q=0.8",
            ),
        )
        val patterns = listOf(
            Regex("client_id=([a-zA-Z0-9]{32})"),
            Regex("\"client_id\"\\s*:\\s*\"([a-zA-Z0-9]{32})\""),
            Regex("clientId\\s*:\\s*\"([a-zA-Z0-9]{32})\""),
        )

        fun findIn(text: String): String? = patterns.firstNotNullOfOrNull { regex ->
            regex.find(text)?.groupValues?.getOrNull(1)
        }

        // Иногда client_id лежит не в HTML, а в подключённом скрипте.
        val scriptUrls = Regex("https://a-v2\\.sndcdn\\.com/assets/[A-Za-z0-9_./-]+\\.js")
            .findAll(html)
            .map { it.value }
            .distinct()
            .take(6)
            .toList()
        val found = findIn(html) ?: scriptUrls.firstNotNullOfOrNull { scriptUrl ->
            try {
                findIn(Http.bodyString(scriptUrl, mapOf("User-Agent" to Http.BROWSER_USER_AGENT)))
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                null
            }
        }

        if (found != null) {
            cachedClientId = found to now
            SearchDiagnostics.record(
                sourceId = id,
                sourceTitle = title,
                stage = "client_id",
                status = "ok",
                message = "получен из soundcloud.com",
            )
        } else {
            SearchDiagnostics.record(
                sourceId = id,
                sourceTitle = title,
                stage = "client_id",
                status = "error",
                message = "client_id не найден (${html.length} символов, ${scriptUrls.size} скриптов)",
            )
        }
        return found
    }

    /**
     * Один запрос к источнику с отдельным таймаутом и записью в диагностику.
     * Ошибка/таймаут одного пути не должен скрывать результаты другого.
     */
    private suspend fun <T> attempt(
        stage: String,
        timeoutMs: Long = 8_000L,
        block: suspend () -> List<T>,
    ): List<T> {
        val started = System.currentTimeMillis()
        var failure: Throwable? = null
        val result = withTimeoutOrNull(timeoutMs) {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                failure = error
                emptyList()
            }
        }
        SearchDiagnostics.record(
            sourceId = id,
            sourceTitle = title,
            stage = stage,
            status = when {
                result == null -> "timeout"
                failure != null -> "error"
                result.isEmpty() -> "empty"
                else -> "ok"
            },
            elapsedMs = System.currentTimeMillis() - started,
            resultCount = result?.size ?: 0,
            message = failure?.let(SearchDiagnostics::errorText)
                ?: if (result == null) "таймаут ${timeoutMs} мс" else null,
        )
        return result.orEmpty()
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    private companion object {
        const val CLIENT_ID_TTL_MS = 30 * 60 * 1000L

        @Volatile
        var cachedClientId: Pair<String, Long>? = null
    }
}
