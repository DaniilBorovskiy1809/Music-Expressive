package com.expressive.music.data.source

import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.ArtistCatalog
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
import okhttp3.Request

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

    override suspend fun artistCatalog(artistId: String): ArtistCatalog? =
        withContext(Dispatchers.IO) {
            val raw = artistId.trim().takeIf { it.isNotBlank() } ?: return@withContext null
            val clientId = soundCloudClientId() ?: return@withContext null
            suspend fun api(path: String, limit: Int = 50): String? {
                val url = "https://api-v2.soundcloud.com/$path".toHttpUrlOrNull()
                    ?.newBuilder()
                    ?.addQueryParameter("client_id", clientId)
                    ?.addQueryParameter("limit", limit.toString())
                    ?.addQueryParameter("app_locale", "ru")
                    ?.build()
                    ?.toString()
                    ?: return null
                return runCatching { apiBody(url) }.getOrNull()
            }

            var numericId = raw.toLongOrNull()
            if (numericId == null) {
                val resolveUrl = "https://api-v2.soundcloud.com/resolve".toHttpUrlOrNull()
                    ?.newBuilder()
                    ?.addQueryParameter("url", raw)
                    ?.addQueryParameter("client_id", clientId)
                    ?.build()
                    ?.toString()
                    ?: return@withContext null
                val resolved = runCatching { apiBody(resolveUrl) }.getOrNull()
                    ?.let { Http.json.parseToJsonElement(it) as? JsonObject }
                numericId = resolved?.long("id")
            }
            val userId = numericId ?: return@withContext null

            val user = api("users/$userId")?.let {
                Http.json.parseToJsonElement(it) as? JsonObject
            }
            val tracksBody = api("users/$userId/tracks", 60)
            val playlistsBody = api("users/$userId/playlists", 30)
            val tracks = tracksBody
                ?.let { Http.json.parseToJsonElement(it) as? JsonArray }
                ?.filterIsInstance<JsonObject>()
                ?.mapNotNull(::parseDirectTrack)
                .orEmpty()
            val albums = playlistsBody
                ?.let { Http.json.parseToJsonElement(it) as? JsonArray }
                ?.filterIsInstance<JsonObject>()
                ?.mapNotNull(::parseDirectAlbum)
                .orEmpty()
            if (tracks.isEmpty() && albums.isEmpty()) return@withContext null
            val name = user?.str("username")?.trim()?.takeIf { it.isNotBlank() }
            val artwork = user?.str("avatar_url")?.replace("-large.", "-t500x500.")
            ArtistCatalog(
                name = name,
                artworkUri = artwork,
                tracks = tracks,
                albums = albums,
            )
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
                id = item.long("id")?.toString(),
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
            "Accept-Language" to "ru,en;q=0.8",
            "Referer" to "https://soundcloud.com/",
            "Origin" to "https://soundcloud.com",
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
        val durationMs = item.long("duration")
        val fullDurationMs = item.long("full_duration")
        val transcodings = ((item["media"] as? JsonObject)
            ?.get("transcodings") as? JsonArray)
            ?.filterIsInstance<JsonObject>()
            .orEmpty()
        // SoundCloud помечает платные треки policy=SNIP и отдаёт 30-секундные
        // transcodings с snipped=true. Обычные треки (даже MONETIZE/BLACKBOX)
        // при этом играют полностью — их не трогаем.
        val isSnipped = transcodings.any { it.bool("snipped") == true }
        val isTruncated = durationMs != null && fullDurationMs != null &&
            fullDurationMs - durationMs > 2_000L
        val isPreview = item.str("policy").equals("SNIP", ignoreCase = true) ||
            isSnipped ||
            isTruncated
        return Track(
            id = "sc:$numericId",
            title = trackTitle,
            artist = artist,
            durationMs = durationMs,
            artworkUri = artwork,
            playbackUri = NewPipeBridge.PREFIX_SOUNDCLOUD + permalink,
            sourceId = id,
            sourceName = title,
            isPreview = isPreview,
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

    private suspend fun soundCloudClientId(): String? = clientId()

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

    companion object {
        private const val CLIENT_ID_TTL_MS = 30 * 60 * 1000L
        private const val API = "https://api-v2.soundcloud.com"

        @Volatile
        private var cachedClientId: Pair<String, Long>? = null

        /**
         * Новый мобильный сайт SoundCloud отдаёт clientId в HTML, а не в
         * старых a-v2-скриптах. Пробуем m.soundcloud.com и звуковой домен,
         * затем сканируем Next.js-чанки, если идентификатора нет в разметке.
         */
        internal suspend fun clientId(): String? {
            val now = System.currentTimeMillis()
            cachedClientId?.let { (value, savedAt) ->
                if (now - savedAt < CLIENT_ID_TTL_MS) return value
            }

            val headers = mapOf(
                "User-Agent" to Http.BROWSER_USER_AGENT,
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                "Accept-Language" to "ru,en;q=0.8",
            )
            var html = ""
            var lastError: Throwable? = null
            for (page in listOf("https://m.soundcloud.com/", "https://soundcloud.com/")) {
                try {
                    html = Http.bodyString(page, headers)
                    if (html.isNotBlank()) break
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    lastError = error
                }
            }
            if (html.isBlank()) {
                SearchDiagnostics.record(
                    sourceId = "soundcloud",
                    sourceTitle = "SoundCloud",
                    stage = "client_id",
                    status = "error",
                    message = lastError?.let(SearchDiagnostics::errorText) ?: "пустой HTML",
                )
                return null
            }

            val patterns = listOf(
                Regex("""client_id=([a-zA-Z0-9]{32})"""),
                Regex("""["']client_id["']\s*:\s*["']([a-zA-Z0-9]{32})["']"""),
                Regex("""clientId["']?\s*[:=]\s*["']([a-zA-Z0-9]{32})["']"""),
            )
            fun findIn(text: String): String? = patterns.firstNotNullOfOrNull { regex ->
                regex.find(text)?.groupValues?.getOrNull(1)
            }

            val scriptUrls = Regex(
                """https://(?:a-v2|m)\.sndcdn\.com/[A-Za-z0-9_./-]+\.js""",
            ).findAll(html)
                .map { it.value }
                .distinct()
                .take(10)
                .toList()

            var found = findIn(html)
            var foundInScript = false
            if (found == null) {
                for (scriptUrl in scriptUrls) {
                    try {
                        found = findIn(
                            Http.bodyString(
                                scriptUrl,
                                mapOf("User-Agent" to Http.BROWSER_USER_AGENT),
                            ),
                        )
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Throwable) {
                        found = null
                    }
                    if (found != null) {
                        foundInScript = true
                        break
                    }
                }
            }

            if (found != null) {
                cachedClientId = found to now
                SearchDiagnostics.record(
                    sourceId = "soundcloud",
                    sourceTitle = "SoundCloud",
                    stage = "client_id",
                    status = "ok",
                    message = if (foundInScript) "получен из JS" else "получен из HTML",
                )
            } else {
                SearchDiagnostics.record(
                    sourceId = "soundcloud",
                    sourceTitle = "SoundCloud",
                    stage = "client_id",
                    status = "error",
                    message = "client_id не найден (${html.length} символов, ${scriptUrls.size} скриптов)",
                )
            }
            return found
        }

        /**
         * Прямое получение аудиопотока SoundCloud. Нужно как резерв, потому
         * что NewPipe после изменения SoundCloud периодически не отдаёт поток.
         * Для HLS возвращается m3u8 (ExoPlayer HLS умеет его открыть).
         */
        internal data class DirectStream(
            val url: String,
            val codec: String?,
            val bitrateKbps: Int?,
        )

        /**
         * Прямой поток SoundCloud. Сначала берём непрерывные (не snipped)
         * transcoding-и: для обычных треков без подписки это полный HLS,
         * а не 30-секундный AAC-превью.
         */
        internal suspend fun resolveDirectStream(lazyUri: String): DirectStream? {
            val raw = lazyUri.removePrefix(NewPipeBridge.PREFIX_SOUNDCLOUD).trim()
            if (raw.isBlank()) return null
            val clientId = clientId() ?: return null
            val headers = mapOf(
                "User-Agent" to Http.BROWSER_USER_AGENT,
                "Accept" to "application/json",
                "Referer" to "https://soundcloud.com/",
                "Origin" to "https://soundcloud.com",
            )

            val trackUrl = if (raw.startsWith("http", ignoreCase = true)) {
                "$API/resolve".toHttpUrlOrNull()
                    ?.newBuilder()
                    ?.addQueryParameter("url", raw)
                    ?.addQueryParameter("client_id", clientId)
                    ?.build()
                    ?.toString()
            } else {
                val id = raw.removePrefix("id:").removePrefix("track:")
                "$API/tracks/$id".toHttpUrlOrNull()
                    ?.newBuilder()
                    ?.addQueryParameter("client_id", clientId)
                    ?.build()
                    ?.toString()
            } ?: return null

            val track = try {
                Http.json.parseToJsonElement(Http.bodyString(trackUrl, headers)) as? JsonObject
            } catch (_: Throwable) {
                null
            } ?: return null
            if (track.boolOf("streamable") == false) return null

            val authorization = track.textOf("track_authorization").orEmpty()
            val transcodings = ((track["media"] as? JsonObject)
                ?.get("transcodings") as? JsonArray)
                ?.filterIsInstance<JsonObject>()
                .orEmpty()
            val candidates = transcodings.sortedWith(
                compareByDescending<JsonObject> { it.boolOf("snipped") != true }
                    .thenByDescending { transcodingScore(it) },
            )

            for (transcoding in candidates) {
                val transcodingUrl = transcoding.textOf("url") ?: continue
                val mediaUrl = transcodingUrl.toHttpUrlOrNull()
                    ?.newBuilder()
                    ?.addQueryParameter("client_id", clientId)
                    ?.apply {
                        if (authorization.isNotBlank()) {
                            addQueryParameter("track_authorization", authorization)
                        }
                    }
                    ?.build()
                    ?.toString()
                    ?: continue
                val directUrl = resolveMediaUrl(mediaUrl) ?: continue
                return DirectStream(
                    url = directUrl,
                    codec = transcodingCodec(transcoding),
                    bitrateKbps = transcodingBitrate(transcoding),
                )
            }
            return null
        }

        private fun transcodingCodec(item: JsonObject): String? {
            val format = item["format"] as? JsonObject
            val mime = format?.textOf("mime_type").orEmpty().lowercase()
            val preset = item.textOf("preset").orEmpty().lowercase()
            return when {
                mime.contains("opus") || preset.contains("opus") -> "Opus"
                mime.contains("ogg") -> "OGG"
                mime.contains("mp4") || preset.contains("aac") -> "AAC"
                mime.contains("mpeg") || preset.contains("mp3") -> "MP3"
                else -> item.textOf("quality")?.uppercase()
            }
        }

        private fun transcodingBitrate(item: JsonObject): Int? {
            val preset = item.textOf("preset").orEmpty().lowercase()
            Regex("""(\d{2,3})k""", RegexOption.IGNORE_CASE)
                .find(preset)
                ?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
            return when {
                preset.contains("opus_0_0") -> 64
                preset.contains("abr_sq") || item.textOf("quality") == "sq" -> 128
                else -> null
            }
        }

        private fun transcodingScore(item: JsonObject): Int {
            val protocol = (item["format"] as? JsonObject)?.textOf("protocol").orEmpty()
            val quality = item.textOf("quality").orEmpty()
            var score = when {
                protocol == "progressive" -> 110
                protocol == "hls" -> 100
                else -> 10
            }
            if (quality == "sq") score += 20
            if (quality == "lq") score += 5
            return score
        }

        private suspend fun resolveMediaUrl(mediaUrl: String): String? {
            val request = Request.Builder()
                .url(mediaUrl)
                .header("User-Agent", Http.BROWSER_USER_AGENT)
                .header("Accept", "*/*")
                .header("Referer", "https://soundcloud.com/")
                .header("Origin", "https://soundcloud.com")
                .build()
            return Http.newCall(request).use { response ->
                if (!response.isSuccessful) return null
                val finalUrl = response.request.url.toString()
                if (finalUrl != mediaUrl) return finalUrl
                val body = runCatching { response.body?.string().orEmpty() }.getOrDefault("")
                if (body.trimStart().startsWith("#EXTM3U")) return finalUrl
                val obj = runCatching {
                    Http.json.parseToJsonElement(body) as? JsonObject
                }.getOrNull()
                val fromJson = obj?.textOf("url")
                    ?: obj?.textOf("redirect")
                    ?: obj?.textOf("location")
                fromJson?.takeIf { it.startsWith("http") }
            }
        }

        private fun JsonObject.textOf(key: String): String? =
            (this[key] as? JsonPrimitive)?.contentOrNull

        private fun JsonObject.boolOf(key: String): Boolean? =
            (this[key] as? JsonPrimitive)?.booleanOrNull
    }
}
