package com.expressive.music.data.source

import android.net.Uri
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.Track
import com.expressive.music.data.model.TrackKeys
import com.expressive.music.data.net.Http
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Serializable
data class EclipseSettingField(
    val key: String,
    val label: String,
    val type: String = "text",
    val defaultValue: String = "",
    val required: Boolean = false,
    val secret: Boolean = false,
    val options: List<String> = emptyList(),
)

@Serializable
data class EclipsePluginConfig(
    val id: String,
    val name: String,
    val version: String = "1.0.0",
    val description: String? = null,
    val icon: String? = null,
    val manifestUrl: String,
    val baseUrl: String,
    val resources: List<String> = emptyList(),
    val types: List<String> = emptyList(),
    val settingsSchema: List<EclipseSettingField> = emptyList(),
    val userSettings: Map<String, String> = emptyMap(),
) {
    val sourceId: String get() = "${EclipsePluginSource.SOURCE_PREFIX}$id"

    fun hasResource(resource: String): Boolean {
        if (resources.isEmpty()) return true
        return resources.any { it.equals(resource, ignoreCase = true) }
    }
}

data class EclipseSearchBundle(
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val notice: String? = null,
)

data class EclipseResolvedStream(
    val url: String,
    val codec: String? = null,
    val bitrateKbps: Int? = null,
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
    val encrypted: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
    val note: String? = null,
)

/**
 * Протокол плагинов/аддонов Eclipse Music (`manifest.json`, `/search`, `/stream/{id}`,
 * `/album/{id}`, `/artist/{id}`, `/playlist/{id}`, `/resolve-isrc`).
 */
object EclipsePluginProtocol {

    private val artworkKeys = setOf(
        "artwork", "artworkurl", "cover", "coverurl", "coverart", "coverarturl",
        "thumbnail", "thumbnailurl", "image", "imageurl", "poster", "posterurl",
        "picture", "pictureurl", "photo", "icon", "img", "thumb", "albumart",
        "albumarturl",
    )

    private val artworkContainers = setOf(
        "album", "release", "artist", "meta", "metadata", "attributes",
        "images", "image", "artwork", "cover", "thumbnail", "thumbnails",
        "picture", "pictures", "poster", "visuals",
    )

    private val artworkUrlKeys = setOf(
        "url", "src", "href", "link", "large", "medium", "small", "original",
        "full", "file", "path", "image", "imageurl", "artworkurl", "coverurl",
    )

    fun deriveBaseUrl(manifestUrl: String): String {
        val parsed = manifestUrl.trim().toHttpUrlOrNull()
        if (parsed != null) {
            val segments = parsed.pathSegments.filter { it.isNotBlank() }.toMutableList()
            if (segments.lastOrNull().equals("manifest.json", ignoreCase = true)) {
                segments.removeAt(segments.lastIndex)
            }
            val builder = parsed.newBuilder().query(null).fragment(null)
            builder.encodedPath("/" + segments.joinToString("/"))
            return builder.build().toString().trimEnd('/')
        }
        return manifestUrl.trim()
            .substringBefore('?')
            .substringBefore('#')
            .removeSuffix("/manifest.json")
            .trimEnd('/')
    }

    fun candidateManifestUrls(rawInput: String): List<String> {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return emptyList()
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val parsed = withScheme.toHttpUrlOrNull() ?: return listOf(withScheme)
        val path = parsed.encodedPath
        return if (path.endsWith("/manifest.json", ignoreCase = true)) {
            listOf(parsed.toString())
        } else {
            val withManifest = parsed.newBuilder()
                .encodedPath(path.trimEnd('/') + "/manifest.json")
                .build()
                .toString()
            listOf(withManifest, parsed.toString()).distinct()
        }
    }

    fun buildEndpointUrl(
        plugin: EclipsePluginConfig,
        path: String,
        queryParams: Map<String, String> = emptyMap(),
    ): String {
        val base = plugin.baseUrl.trimEnd('/')
        val cleanPath = path.trimStart('/')
        val urlBuilder = "$base/$cleanPath".toHttpUrlOrNull()?.newBuilder()
            ?: return "$base/$cleanPath"

        // Если manifestUrl содержал query-параметры конфигурации (например ?token=...), сохраняем их.
        plugin.manifestUrl.toHttpUrlOrNull()?.let { manifest ->
            for (i in 0 until manifest.querySize) {
                val k = manifest.queryParameterName(i)
                val v = manifest.queryParameterValue(i)
                if (v != null && !queryParams.containsKey(k)) {
                    urlBuilder.addQueryParameter(k, v)
                }
            }
        }
        queryParams.forEach { (k, v) ->
            urlBuilder.setQueryParameter(k, v)
        }
        return urlBuilder.build().toString()
    }

    fun parseManifest(
        rawJson: String,
        manifestUrl: String,
        existingSettings: Map<String, String> = emptyMap(),
    ): EclipsePluginConfig {
        val obj = Http.json.parseToJsonElement(rawJson) as? JsonObject
            ?: throw IllegalStateException("Некорректный manifest.json: ожидается JSON-объект")

        val rawId = obj.str("id")?.trim()?.takeIf { it.isNotBlank() }
            ?: manifestUrl.toHttpUrlOrNull()?.host?.takeIf { it.isNotBlank() }
            ?: "addon_${manifestUrl.hashCode().toUInt()}"
        val safeId = rawId.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val name = obj.str("name")?.trim()?.takeIf { it.isNotBlank() } ?: safeId
        val version = obj.str("version")?.trim()?.takeIf { it.isNotBlank() } ?: "1.0.0"
        val description = obj.str("description")?.trim()?.takeIf { it.isNotBlank() }
        val baseUrl = deriveBaseUrl(manifestUrl)
        val icon = (obj.str("icon") ?: obj.str("logo"))?.trim()?.takeIf { it.isNotBlank() }
            ?.let { raw ->
                if (raw.startsWith("http://", ignoreCase = true) ||
                    raw.startsWith("https://", ignoreCase = true) ||
                    raw.startsWith("//")
                ) {
                    if (raw.startsWith("//")) "https:$raw" else raw
                } else {
                    baseUrl.toHttpUrlOrNull()?.resolve(raw)?.toString() ?: raw
                }
            }

        val resources = obj.arr("resources").mapNotNull { el ->
            when (el) {
                is JsonPrimitive -> el.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                is JsonObject -> el.str("name")?.trim()?.takeIf { it.isNotBlank() }
                else -> null
            }
        }
        val types = obj.arr("types").mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }

        val schema = parseSettingsSchema(obj["settings"])
        val mergedSettings = buildMap {
            schema.forEach { field ->
                val saved = existingSettings[field.key]
                if (saved != null) put(field.key, saved)
                else if (field.defaultValue.isNotBlank()) put(field.key, field.defaultValue)
            }
            existingSettings.forEach { (k, v) ->
                if (!containsKey(k)) put(k, v)
            }
        }

        return EclipsePluginConfig(
            id = safeId,
            name = name,
            version = version,
            description = description,
            icon = icon,
            manifestUrl = manifestUrl,
            baseUrl = baseUrl,
            resources = resources,
            types = types,
            settingsSchema = schema,
            userSettings = mergedSettings,
        )
    }

    private fun parseSettingsSchema(element: JsonElement?): List<EclipseSettingField> {
        return when (element) {
            is JsonArray -> element.filterIsInstance<JsonObject>().mapNotNull { item ->
                val key = (item.str("key") ?: item.str("id") ?: item.str("name"))
                    ?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val label = (item.str("label") ?: item.str("title") ?: item.str("name") ?: key).trim()
                val type = (item.str("type") ?: "text").lowercase()
                val options = item.arr("options").mapNotNull { opt ->
                    when (opt) {
                        is JsonPrimitive -> opt.contentOrNull
                        is JsonObject -> opt.str("value") ?: opt.str("label")
                        else -> null
                    }
                }
                EclipseSettingField(
                    key = key,
                    label = label,
                    type = type,
                    defaultValue = item.str("default").orEmpty(),
                    required = item.bool("required") == true,
                    secret = item.bool("secret") == true || type == "password",
                    options = options,
                )
            }
            is JsonObject -> element.entries.mapNotNull { (key, value) ->
                val item = value as? JsonObject ?: return@mapNotNull null
                val label = (item.str("label") ?: item.str("title") ?: key).trim()
                val type = (item.str("type") ?: "text").lowercase()
                EclipseSettingField(
                    key = key,
                    label = label,
                    type = type,
                    defaultValue = item.str("default").orEmpty(),
                    required = item.bool("required") == true,
                    secret = item.bool("secret") == true || type == "password",
                )
            }
            else -> emptyList()
        }
    }

    fun parseSearchResponse(
        rawJson: String,
        plugin: EclipsePluginConfig,
        limit: Int = 25,
    ): EclipseSearchBundle {
        val root = Http.json.parseToJsonElement(rawJson)
        val rootObj = root as? JsonObject
        val notice = parseNotice(rootObj?.get("notice"))

        val tracks = ArrayList<Track>()
        val albums = ArrayList<Album>()
        val artists = ArrayList<Artist>()

        if (root is JsonArray) {
            root.filterIsInstance<JsonObject>().forEach { item ->
                classifyItem(item, plugin, tracks, albums, artists)
            }
        } else if (rootObj != null) {
            rootObj.arr("results").filterIsInstance<JsonObject>().forEach { item ->
                classifyItem(item, plugin, tracks, albums, artists)
            }
            rootObj.arr("items").filterIsInstance<JsonObject>().forEach { item ->
                classifyItem(item, plugin, tracks, albums, artists)
            }
            rootObj.arr("data").filterIsInstance<JsonObject>().forEach { item ->
                classifyItem(item, plugin, tracks, albums, artists)
            }
            rootObj.arr("metas").filterIsInstance<JsonObject>().forEach { item ->
                classifyItem(item, plugin, tracks, albums, artists)
            }
            rootObj.arr("tracks").filterIsInstance<JsonObject>().forEach { item ->
                parseTrackItem(item, plugin)?.let(tracks::add)
            }
            rootObj.arr("albums").filterIsInstance<JsonObject>().forEach { item ->
                parseAlbumItem(item, plugin)?.let(albums::add)
            }
            rootObj.arr("artists").filterIsInstance<JsonObject>().forEach { item ->
                parseArtistItem(item, plugin)?.let(artists::add)
            }
            rootObj.arr("playlists").filterIsInstance<JsonObject>().forEach { item ->
                parseAlbumItem(item, plugin)?.let(albums::add)
            }
        }

        val uniqueTracks = tracks.distinctBy { it.id }.take(limit)
        val uniqueAlbums = albums.distinctBy { it.key }.take(limit)
        val uniqueArtists = artists.distinctBy { it.name.lowercase() }.take(limit)

        // Некоторые плагины отдают обложку только на треках, хотя сам альбом/
        // исполнитель в выдаче есть отдельным объектом. Подтягиваем её, чтобы
        // карточки не оставались пустыми.
        val enrichedAlbums = uniqueAlbums.map { album ->
            if (album.artworkUri != null) return@map album
            val cover = uniqueTracks.firstOrNull { track ->
                TrackKeys.normalize(track.album.orEmpty()) == TrackKeys.normalize(album.title) &&
                    (track.artist.isBlank() || album.artist.isBlank() ||
                        TrackKeys.normalize(track.artist) == TrackKeys.normalize(album.artist))
            }?.artworkUri
            if (cover == null) album else album.copy(artworkUri = cover)
        }
        val enrichedArtists = uniqueArtists.map { artist ->
            if (artist.artworkUri != null) return@map artist
            val cover = uniqueTracks.firstOrNull { track ->
                TrackKeys.normalize(track.artist) == TrackKeys.normalize(artist.name)
            }?.artworkUri
            if (cover == null) artist else artist.copy(artworkUri = cover)
        }

        return EclipseSearchBundle(
            tracks = uniqueTracks,
            albums = enrichedAlbums,
            artists = enrichedArtists,
            notice = notice,
        )
    }

    private fun classifyItem(
        item: JsonObject,
        plugin: EclipsePluginConfig,
        tracks: MutableList<Track>,
        albums: MutableList<Album>,
        artists: MutableList<Artist>,
    ) {
        when (item.str("type")?.lowercase()) {
            "album", "release", "playlist" -> parseAlbumItem(item, plugin)?.let(albums::add)
            "artist" -> parseArtistItem(item, plugin)?.let(artists::add)
            else -> parseTrackItem(item, plugin)?.let(tracks::add)
        }
    }

    fun parseAlbumTracksResponse(
        rawJson: String,
        albumKey: String,
        plugin: EclipsePluginConfig,
    ): List<Track> {
        val root = Http.json.parseToJsonElement(rawJson)
        val obj = root as? JsonObject
        val albumTitle = obj?.let { it.str("name") ?: it.str("title") }
        val albumArtist = obj?.let { extractArtist(it) }
        val albumArtwork = obj?.let { extractArtwork(it, plugin) }
        val items = when {
            root is JsonArray -> root.filterIsInstance<JsonObject>()
            obj != null -> {
                (obj.arr("tracks").takeIf { it.isNotEmpty() }
                    ?: obj.arr("results").takeIf { it.isNotEmpty() }
                    ?: obj.arr("items").takeIf { it.isNotEmpty() }
                    ?: obj.arr("data"))
                    .filterIsInstance<JsonObject>()
            }
            else -> emptyList()
        }
        return items.mapNotNull { item ->
            parseTrackItem(
                item = item,
                plugin = plugin,
                fallbackAlbum = albumTitle,
                fallbackAlbumKey = albumKey,
                fallbackArtist = albumArtist,
                fallbackArtwork = albumArtwork,
            )
        }
    }

    fun parseArtistResponse(
        rawJson: String,
        plugin: EclipsePluginConfig,
    ): Pair<List<Track>, List<Album>> {
        val obj = Http.json.parseToJsonElement(rawJson) as? JsonObject
            ?: return emptyList<Track>() to emptyList()
        val tracks = (obj.arr("tracks").takeIf { it.isNotEmpty() } ?: obj.arr("topTracks"))
            .filterIsInstance<JsonObject>()
            .mapNotNull { parseTrackItem(it, plugin) }
        val albums = obj.arr("albums")
            .filterIsInstance<JsonObject>()
            .mapNotNull { parseAlbumItem(it, plugin) }
            .map { album ->
                if (album.artworkUri != null) return@map album
                val cover = tracks.firstOrNull { track ->
                    TrackKeys.normalize(track.album.orEmpty()) == TrackKeys.normalize(album.title)
                }?.artworkUri
                if (cover == null) album else album.copy(artworkUri = cover)
            }
        return tracks to albums
    }

    fun parsePlaylistResponse(
        rawJson: String,
        plugin: EclipsePluginConfig,
    ): List<Track> = parseAlbumTracksResponse(rawJson, "", plugin)

    fun parseStreamResponse(
        rawJson: String,
        requestedQuality: StreamQuality,
    ): EclipseResolvedStream? {
        val root = Http.json.parseToJsonElement(rawJson) as? JsonObject ?: return null
        val notice = parseNotice(root["notice"])

        // Вариант 1: прямой объект { "url": "...", "codec": "flac", "sampleRate": 44100, "bitDepth": 16 }
        val directUrl = (root.str("url") ?: root.str("streamUrl"))?.trim()?.takeIf { it.isNotBlank() }
        if (directUrl != null) {
            return EclipseResolvedStream(
                url = directUrl,
                codec = root.str("codec")?.uppercase(),
                bitrateKbps = root.int("bitrate")?.let { if (it > 10_000) it / 1000 else it },
                sampleRateHz = root.int("sampleRate") ?: root.int("sample_rate"),
                bitDepth = root.int("bitDepth") ?: root.int("bit_depth"),
                encrypted = root.bool("encrypted") == true,
                headers = extractHeaders(root["headers"]) + extractProxyHeaders(root["behaviorHints"]),
                note = notice,
            )
        }

        // Вариант 2: массив { "streams": [ { "url": "...", "title": "...", ... } ] }
        val streams = root.arr("streams").filterIsInstance<JsonObject>()
            .filter { !(it.str("url") ?: it.str("streamUrl")).isNullOrBlank() }
        if (streams.isEmpty()) return null

        val sorted = streams.sortedWith(
            compareByDescending<JsonObject> { stream ->
                val text = "${stream.str("codec").orEmpty()} ${stream.str("title").orEmpty()} ${stream.str("description").orEmpty()} ${stream.str("url").orEmpty()}"
                    .lowercase()
                val isFlac = text.contains("flac") || text.contains("lossless")
                if (requestedQuality == StreamQuality.LOSSLESS) isFlac else !isFlac
            }.thenByDescending { stream ->
                stream.int("bitrate") ?: 0
            },
        )
        val chosen = sorted.first()
        val chosenUrl = (chosen.str("url") ?: chosen.str("streamUrl"))?.trim() ?: return null
        val desc = listOfNotNull(chosen.str("title"), chosen.str("description"), notice)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" · ")
            .ifBlank { null }

        return EclipseResolvedStream(
            url = chosenUrl,
            codec = chosen.str("codec")?.uppercase() ?: inferCodecFromText(
                "${chosen.str("title").orEmpty()} ${chosen.str("description").orEmpty()} $chosenUrl",
            ),
            bitrateKbps = chosen.int("bitrate")?.let { if (it > 10_000) it / 1000 else it },
            sampleRateHz = chosen.int("sampleRate") ?: chosen.int("sample_rate"),
            bitDepth = chosen.int("bitDepth") ?: chosen.int("bit_depth"),
            encrypted = chosen.bool("encrypted") == true,
            headers = extractHeaders(chosen["headers"]) + extractProxyHeaders(chosen["behaviorHints"]),
            note = desc,
        )
    }

    fun parseStreamOptions(rawJson: String): List<EclipseResolvedStream> {
        val root = Http.json.parseToJsonElement(rawJson) as? JsonObject ?: return emptyList()
        val notice = parseNotice(root["notice"])
        val directUrl = (root.str("url") ?: root.str("streamUrl"))
            ?.trim()?.takeIf { it.isNotBlank() }
        if (directUrl != null) {
            return listOf(
                EclipseResolvedStream(
                    url = directUrl,
                    codec = root.str("codec")?.uppercase(),
                    bitrateKbps = root.int("bitrate")?.let { if (it > 10_000) it / 1000 else it },
                    sampleRateHz = root.int("sampleRate") ?: root.int("sample_rate"),
                    bitDepth = root.int("bitDepth") ?: root.int("bit_depth"),
                    encrypted = root.bool("encrypted") == true,
                    headers = extractHeaders(root["headers"]) + extractProxyHeaders(root["behaviorHints"]),
                    note = notice,
                ),
            )
        }
        return root.arr("streams").filterIsInstance<JsonObject>().mapNotNull { stream ->
            val url = (stream.str("url") ?: stream.str("streamUrl"))
                ?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val desc = listOfNotNull(
                stream.str("title"),
                stream.str("description"),
                notice,
            ).filter { it.isNotBlank() }.distinct().joinToString(" · ").ifBlank { null }
            EclipseResolvedStream(
                url = url,
                codec = stream.str("codec")?.uppercase() ?: inferCodecFromText(
                    "${stream.str("title").orEmpty()} ${stream.str("description").orEmpty()} $url",
                ),
                bitrateKbps = stream.int("bitrate")?.let { if (it > 10_000) it / 1000 else it },
                sampleRateHz = stream.int("sampleRate") ?: stream.int("sample_rate"),
                bitDepth = stream.int("bitDepth") ?: stream.int("bit_depth"),
                encrypted = stream.bool("encrypted") == true,
                headers = extractHeaders(stream["headers"]) + extractProxyHeaders(stream["behaviorHints"]),
                note = desc,
            )
        }
    }

    private fun parseTrackItem(
        item: JsonObject,
        plugin: EclipsePluginConfig,
        fallbackAlbum: String? = null,
        fallbackAlbumKey: String? = null,
        fallbackArtist: String? = null,
        fallbackArtwork: String? = null,
    ): Track? {
        val rawId = (item.str("id") ?: item.str("trackId"))?.trim()?.takeIf { it.isNotBlank() }
            ?: return null
        val title = (item.str("name") ?: item.str("title"))?.trim()?.takeIf { it.isNotBlank() }
            ?: return null
        val artist = extractArtist(item).ifBlank { fallbackArtist.orEmpty() }
        val albumObj = item["album"] as? JsonObject
        val albumName = (albumObj?.str("name") ?: albumObj?.str("title") ?: item.str("album"))
            ?.trim()?.takeIf { it.isNotBlank() }
            ?: fallbackAlbum
        val albumId = (item.str("albumId") ?: item.str("album_id") ?: albumObj?.str("id"))
            ?.trim()?.takeIf { it.isNotBlank() }
        val albumKey = albumId?.let { "${plugin.sourceId}|$it" } ?: fallbackAlbumKey
        val artwork = extractArtwork(item, plugin) ?: fallbackArtwork
        val artistId = extractArtistId(item)
        val isVideo = item.bool("isVideo") == true || item.bool("video") == true ||
            item.str("type")?.equals("video", ignoreCase = true) == true ||
            item.str("mediaType")?.equals("video", ignoreCase = true) == true
        val durationMs = item.long("durationMs")
            ?: item.long("duration_ms")
            ?: item.long("duration")?.let { d -> if (d in 1..99_999) d * 1000L else d }
        val isrc = item.str("isrc")?.trim()?.takeIf { it.isNotBlank() }
        val directStream = (item.str("streamUrl") ?: item.str("url"))
            ?.trim()?.takeIf { Http.isHttpUrl(it) && !plugin.hasResource("stream") }

        val playbackUri = directStream ?: buildLazyTrackUri(
            pluginId = plugin.id,
            trackId = rawId,
            isrc = isrc,
        )

        return Track(
            id = "eclipse:${plugin.id}:$rawId",
            title = title,
            artist = artist,
            album = albumName,
            albumKey = albumKey,
            durationMs = durationMs?.takeIf { it > 0L },
            artworkUri = artwork,
            playbackUri = playbackUri,
            sourceId = plugin.sourceId,
            sourceName = plugin.name,
            isVideo = isVideo,
            artistId = artistId,
            trackNumber = item.int("trackNumber") ?: item.int("track_number"),
            year = item.str("year") ?: item.str("releaseDate")?.take(4),
        )
    }

    private fun parseAlbumItem(item: JsonObject, plugin: EclipsePluginConfig): Album? {
        val rawId = (item.str("id") ?: item.str("albumId"))?.trim()?.takeIf { it.isNotBlank() }
            ?: return null
        val title = (item.str("name") ?: item.str("title"))?.trim()?.takeIf { it.isNotBlank() }
            ?: return null
        return Album(
            key = "${plugin.sourceId}|$rawId",
            title = title,
            artist = extractArtist(item).ifBlank { plugin.name },
            artworkUri = extractArtwork(item, plugin),
            trackCount = item.int("trackCount") ?: item.int("track_count") ?: 0,
            year = (item.int("year") ?: item.str("releaseDate")?.take(4)?.toIntOrNull()),
            sourceId = plugin.sourceId,
            sourceName = plugin.name,
        )
    }

    private fun parseArtistItem(item: JsonObject, plugin: EclipsePluginConfig): Artist? {
        val name = (item.str("name") ?: item.str("title"))?.trim()?.takeIf { it.isNotBlank() }
            ?: return null
        return Artist(
            name = name,
            trackCount = item.int("trackCount") ?: 0,
            artworkUri = extractArtwork(item, plugin),
            sourceId = plugin.sourceId,
            sourceName = plugin.name,
            id = (item.str("id") ?: item.str("artistId") ?: item.str("artist_id"))
                ?.trim()?.takeIf { it.isNotBlank() },
        )
    }

    fun buildLazyTrackUri(
        pluginId: String,
        trackId: String,
        isrc: String? = null,
    ): String {
        val builder = Uri.Builder()
            .scheme("eclipse")
            .authority(pluginId)
            .appendPath("track")
            .appendQueryParameter("id", trackId)
        if (!isrc.isNullOrBlank()) {
            builder.appendQueryParameter("isrc", isrc)
        }
        return builder.build().toString()
    }

    fun parseLazyTrackUri(lazyUri: String): Triple<String, String, String?>? {
        if (!lazyUri.startsWith(EclipsePluginSource.PREFIX)) return null
        val parsed = runCatching { Uri.parse(lazyUri) }.getOrNull() ?: return null
        val pluginId = parsed.authority?.takeIf { it.isNotBlank() } ?: return null
        val trackId = parsed.getQueryParameter("id")?.takeIf { it.isNotBlank() }
            ?: parsed.lastPathSegment?.takeIf { it.isNotBlank() }
            ?: return null
        val isrc = parsed.getQueryParameter("isrc")?.takeIf { it.isNotBlank() }
        return Triple(pluginId, trackId, isrc)
    }

    private fun extractArtist(item: JsonObject): String {
        item.str("artist")?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        (item["artist"] as? JsonObject)?.str("name")?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        val arr = item.arr("artists")
        if (arr.isNotEmpty()) {
            val names = arr.mapNotNull { el ->
                when (el) {
                    is JsonPrimitive -> el.contentOrNull?.trim()
                    is JsonObject -> el.str("name")?.trim()
                    else -> null
                }?.takeIf { it.isNotBlank() }
            }
            if (names.isNotEmpty()) return names.joinToString(", ")
        }
        return item.str("artistName")?.trim().orEmpty()
    }

    private fun extractArtistId(item: JsonObject): String? {
        (item["artist"] as? JsonObject)?.let { artist ->
            (artist.str("id") ?: artist.long("id")?.toString())
                ?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        }
        (item.str("artistId") ?: item.str("artist_id") ?: item.long("artistId")?.toString())
            ?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        val artists = item.arr("artists").filterIsInstance<JsonObject>()
        return artists.firstOrNull()
            ?.let { it.str("id") ?: it.long("id")?.toString() }
            ?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun normalizedArtworkKey(value: String): String =
        value.lowercase().filter { it.isLetterOrDigit() }

    private fun extractArtwork(
        item: JsonObject,
        plugin: EclipsePluginConfig? = null,
        depth: Int = 0,
    ): String? {
        if (depth > 3) return null

        for ((key, value) in item.entries) {
            if (normalizedArtworkKey(key) !in artworkKeys) continue
            artworkValue(value, plugin, depth + 1)?.let { return it }
        }

        for ((key, value) in item.entries) {
            if (normalizedArtworkKey(key) !in artworkContainers) continue
            val found = when (value) {
                is JsonObject -> extractArtwork(value, plugin, depth + 1)
                is JsonArray -> value.filterIsInstance<JsonObject>()
                    .firstNotNullOfOrNull { extractArtwork(it, plugin, depth + 1) }
                else -> null
            }
            if (found != null) return found
        }
        return null
    }

    private fun artworkValue(
        element: JsonElement,
        plugin: EclipsePluginConfig?,
        depth: Int,
    ): String? = when (element) {
        is JsonPrimitive -> element.contentOrNull
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { resolveArtworkUrl(it, plugin) }
        is JsonObject -> {
            element.entries.firstOrNull { normalizedArtworkKey(it.key) in artworkUrlKeys }
                ?.value
                ?.let { artworkValue(it, plugin, depth + 1) }
                ?: element.entries.firstOrNull { normalizedArtworkKey(it.key) in artworkKeys }
                    ?.value
                    ?.let { artworkValue(it, plugin, depth + 1) }
                ?: element.entries.firstOrNull { normalizedArtworkKey(it.key) in artworkContainers }
                    ?.value
                    ?.let { artworkValue(it, plugin, depth + 1) }
        }
        is JsonArray -> element.mapNotNull { artworkValue(it, plugin, depth + 1) }.lastOrNull()
        else -> null
    }

    private fun resolveArtworkUrl(raw: String, plugin: EclipsePluginConfig?): String {
        val value = raw.trim()
        if (value.startsWith("http://", ignoreCase = true) ||
            value.startsWith("https://", ignoreCase = true)
        ) {
            return value
        }
        if (value.startsWith("//")) return "https:$value"
        if (value.startsWith("data:", ignoreCase = true) ||
            value.startsWith("content:", ignoreCase = true) ||
            value.startsWith("file:", ignoreCase = true) ||
            value.startsWith("android.resource:", ignoreCase = true)
        ) {
            return value
        }
        val base = plugin?.baseUrl?.toHttpUrlOrNull()
            ?: plugin?.manifestUrl?.toHttpUrlOrNull()
        return base?.resolve(value)?.toString() ?: value
    }

    private fun extractHeaders(el: JsonElement?): Map<String, String> {
        val obj = el as? JsonObject ?: return emptyMap()
        return obj.entries.mapNotNull { (k, v) ->
            (v as? JsonPrimitive)?.contentOrNull?.let { k to it }
        }.toMap()
    }

    private fun extractProxyHeaders(behaviorHintsEl: JsonElement?): Map<String, String> {
        val hints = behaviorHintsEl as? JsonObject ?: return emptyMap()
        val proxy = hints["proxyHeaders"] as? JsonObject ?: return emptyMap()
        return extractHeaders(proxy["request"])
    }

    private fun parseNotice(el: JsonElement?): String? {
        val obj = el as? JsonObject ?: return null
        val title = obj.str("title")?.trim()
        val msg = obj.str("message")?.trim()
        return listOfNotNull(title, msg).filter { it.isNotBlank() }.joinToString(": ").ifBlank { null }
    }

    private fun inferCodecFromText(text: String): String? {
        val low = text.lowercase()
        return when {
            low.contains("flac") -> "FLAC"
            low.contains("alac") -> "ALAC"
            low.contains("opus") -> "Opus"
            low.contains("aac") || low.contains(".m4a") -> "AAC"
            low.contains("mp3") -> "MP3"
            low.contains("ogg") -> "OGG"
            low.contains("wav") -> "WAV"
            else -> null
        }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    private fun JsonObject.arr(key: String): JsonArray =
        (this[key] as? JsonArray) ?: JsonArray(emptyList())
}
