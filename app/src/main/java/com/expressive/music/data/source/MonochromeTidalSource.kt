package com.expressive.music.data.source

import android.util.Base64
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Monochrome (TIDAL Hi-Fi / Lossless) источник:
 * автоматически подтягивает актуальный список инстансов Monochrome,
 * ищет треки с обложками TIDAL и лениво получает прямой поток по клику.
 */
class MonochromeTidalSource : MusicSource {

    override val id: String = "monochrome"
    override val title: String = "Monochrome (TIDAL)"

    companion object {
        const val PREFIX = "monochrome://"
        private const val INSTANCES_JSON_URL =
            "https://raw.githubusercontent.com/monochrome-music/monochrome/main/public/instances.json"

        private val defaultApiInstances = listOf(
            "https://eu-central.monochrome.tf",
            "https://us-west.monochrome.tf",
            "https://arran.monochrome.tf",
            "https://api.monochrome.tf",
            "https://wolf.qqdl.site",
            "https://maus.qqdl.site",
            "https://vogel.qqdl.site",
            "https://hund.qqdl.site",
            "https://tidal.kinoplus.online",
        )

        private val defaultStreamInstances = listOf(
            "https://arran.monochrome.tf",
            "https://wolf.qqdl.site",
            "https://maus.qqdl.site",
            "https://vogel.qqdl.site",
            "https://katze.qqdl.site",
            "https://hund.qqdl.site",
        )

        @Volatile
        private var cachedApi: List<String> = defaultApiInstances

        @Volatile
        private var cachedStream: List<String> = defaultStreamInstances

        @Volatile
        private var lastInstancesFetchMs: Long = 0L

        private val streamCache = ConcurrentHashMap<String, Pair<String, Long>>()
        private const val CACHE_TTL_MS = 30 * 60 * 1000L

        private suspend fun refreshInstancesIfNeeded() {
            val now = System.currentTimeMillis()
            if (now - lastInstancesFetchMs < 15 * 60 * 1000L) return
            lastInstancesFetchMs = now
            runCatching {
                val body = Http.bodyString(INSTANCES_JSON_URL)
                val obj = Http.json.parseToJsonElement(body) as? JsonObject ?: return@runCatching
                val api = (obj["api"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trimEnd('/') }
                    ?.filter { it.startsWith("http") }
                val stream = (obj["streaming"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trimEnd('/') }
                    ?.filter { it.startsWith("http") }
                if (!api.isNullOrEmpty()) cachedApi = api
                if (!stream.isNullOrEmpty()) cachedStream = stream
            }
        }

        suspend fun resolvePlayableUrl(lazyUri: String): String? = withContext(Dispatchers.IO) {
            if (!lazyUri.startsWith(PREFIX)) return@withContext lazyUri
            val trackId = lazyUri.removePrefix(PREFIX).trim()
            if (trackId.isBlank()) return@withContext null

            val now = System.currentTimeMillis()
            streamCache[trackId]?.let { (url, ts) ->
                if (now - ts < CACHE_TTL_MS) return@withContext url
            }

            refreshInstancesIfNeeded()
            val qualities = listOf("HIGH", "LOSSLESS")
            for (mirror in cachedStream) {
                for (quality in qualities) {
                    val reqUrl = "$mirror/track/".toHttpUrlOrNull()
                        ?.newBuilder()
                        ?.addQueryParameter("id", trackId)
                        ?.addQueryParameter("quality", quality)
                        ?.build()
                        ?.toString()
                        ?: continue

                    val resolved = runCatching {
                        val body = Http.bodyString(reqUrl)
                        extractStreamUrl(body)
                    }.getOrNull()

                    if (!resolved.isNullOrBlank()) {
                        streamCache[trackId] = resolved to now
                        return@withContext resolved
                    }
                }
            }
            null
        }

        private fun extractStreamUrl(body: String): String? {
            val el = runCatching { Http.json.parseToJsonElement(body) }.getOrNull() ?: return null
            val obj = when (el) {
                is JsonObject -> (el["data"] as? JsonObject) ?: el
                is JsonArray -> el.filterIsInstance<JsonObject>().firstOrNull {
                    it.containsKey("OriginalTrackUrl") || it.containsKey("manifest")
                }
                else -> null
            } ?: return null

            // 1) Прямая ссылка OriginalTrackUrl
            (obj["OriginalTrackUrl"] as? JsonPrimitive)?.contentOrNull
                ?.takeIf { it.startsWith("http") }
                ?.let { return it }

            // 2) Base64-манифест TIDAL (JSON с полем urls[])
            val manifestB64 = (obj["manifest"] as? JsonPrimitive)?.contentOrNull ?: return null
            val decoded = runCatching {
                String(Base64.decode(manifestB64, Base64.DEFAULT), Charsets.UTF_8)
            }.getOrNull() ?: return null
            val manifestObj = runCatching { Http.json.parseToJsonElement(decoded) }.getOrNull() as? JsonObject
                ?: return null
            val urls = manifestObj["urls"] as? JsonArray ?: return null
            return urls.firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { u -> u.startsWith("http") } }
        }
    }

    private val tidalTrackUrlRegex = Regex("""tidal\.com/(?:browse/)?track/(\d+)""", RegexOption.IGNORE_CASE)

    override suspend fun search(query: String, limit: Int): List<Track> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        refreshInstancesIfNeeded()

        for (mirror in cachedApi) {
            val url = "$mirror/search/".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addQueryParameter("s", query)
                ?.build()
                ?.toString()
                ?: continue

            val found = runCatching {
                val body = Http.bodyString(url)
                parseSearchResponse(body, limit)
            }.getOrNull()

            if (!found.isNullOrEmpty()) return@withContext found
        }
        emptyList()
    }

    override suspend fun resolveUrl(url: String): List<Track> {
        val trackId = tidalTrackUrlRegex.find(url)?.groupValues?.getOrNull(1) ?: return emptyList()
        return listOf(
            Track(
                id = "monochrome:$trackId",
                title = "TIDAL Track #$trackId",
                artist = "Monochrome (TIDAL)",
                playbackUri = PREFIX + trackId,
                sourceId = id,
                sourceName = title,
            ),
        )
    }

    private fun parseSearchResponse(body: String, limit: Int): List<Track> {
        val root = Http.json.parseToJsonElement(body) as? JsonObject ?: return emptyList()
        val data = (root["data"] as? JsonObject) ?: root
        val items = (data["items"] as? JsonArray)
            ?: ((data["tracks"] as? JsonObject)?.get("items") as? JsonArray)
            ?: return emptyList()

        return items.filterIsInstance<JsonObject>().take(limit).mapNotNull { item ->
            val trackId = item.longVal("id")?.toString()
                ?: item.str("id")
                ?: return@mapNotNull null
            val trackTitle = item.str("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val artistObj = item["artist"] as? JsonObject
            val artistsArr = item["artists"] as? JsonArray
            val artistName = artistObj?.str("name")
                ?: artistsArr?.filterIsInstance<JsonObject>()?.firstOrNull()?.str("name")
                ?: "Неизвестный"
            val albumObj = item["album"] as? JsonObject
            val albumTitle = albumObj?.str("title")
            val coverUuid = albumObj?.str("cover")
            val artworkUrl = coverUuid?.takeIf { it.isNotBlank() }?.let {
                "https://resources.tidal.com/images/${it.replace('-', '/')}/640x640.jpg"
            }
            val durationMs = item.longVal("duration")?.times(1000L)

            Track(
                id = "monochrome:$trackId",
                title = trackTitle,
                artist = artistName,
                album = albumTitle,
                durationMs = durationMs,
                artworkUri = artworkUrl,
                playbackUri = PREFIX + trackId,
                sourceId = id,
                sourceName = title,
            )
        }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.longVal(key: String): Long? =
        (this[key] as? JsonPrimitive)?.longOrNull
}
