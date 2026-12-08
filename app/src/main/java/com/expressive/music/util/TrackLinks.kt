package com.expressive.music.util

import android.net.Uri
import com.expressive.music.data.model.Track

/**
 * Ссылки на трек, альбом и исполнителя на родной платформе источника.
 * Для каталогов, где в модели нет постоянного ID страницы, используется
 * поиск по названию — он всё равно открывает нужный раздел платформы.
 */
object TrackLinks {

    data class Links(
        val track: String? = null,
        val album: String? = null,
        val artist: String? = null,
    )

    fun of(track: Track): Links = Links(
        track = trackLink(track),
        album = albumLink(track),
        artist = artistLink(track),
    )

    private fun trackLink(track: Track): String? {
        return when (track.sourceId) {
            "ytmusic" -> {
                val id = track.playbackUri.removePrefix("ytmusic://").trim()
                    .ifBlank { track.id.removePrefix("ytmusic:") }
                    .substringBefore('&')
                    .substringBefore('?')
                id.takeIf { it.isNotBlank() }
                    ?.let { "https://music.youtube.com/watch?v=${Uri.encode(it)}" }
            }

            "soundcloud" -> {
                val permalink = track.playbackUri.removePrefix("sc://").trim()
                permalink.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            }

            "yandex" -> {
                val key = track.playbackUri.removePrefix("yandex://").trim()
                    .ifBlank { track.id.removePrefix("yandex:") }
                key.substringBefore(':').takeIf { it.isNotBlank() }
                    ?.let { "https://music.yandex.ru/track/${Uri.encode(it)}" }
            }

            "monochrome" -> {
                val id = track.playbackUri.removePrefix("monochrome://").trim()
                    .ifBlank { track.id.removePrefix("monochrome:") }
                id.takeIf { it.isNotBlank() }
                    ?.let { "https://tidal.com/browse/track/${Uri.encode(it)}" }
            }

            "itunes" -> {
                val id = track.id.removePrefix("itunes:").substringBefore(':')
                val collectionId = track.albumKey
                    ?.substringAfter('|', "")
                    ?.takeIf { it.isNotBlank() }
                if (id.isBlank()) {
                    null
                } else if (collectionId != null) {
                    "https://music.apple.com/us/album/${Uri.encode(collectionId)}?i=${Uri.encode(id)}"
                } else {
                    "https://music.apple.com/us/song/${Uri.encode(id)}"
                }
            }

            "audius" -> searchLink(
                track.sourceId,
                listOf(track.displayArtist, track.title).filter { it.isNotBlank() }.joinToString(" "),
            )

            "archive" -> {
                val path = track.id.removePrefix("archive:")
                val identifier = path.substringBefore('/')
                val fileName = path.substringAfter('/', "")
                if (identifier.isBlank()) {
                    null
                } else if (fileName.isBlank()) {
                    "https://archive.org/details/${Uri.encode(identifier)}"
                } else {
                    val encodedName = fileName.split('/').joinToString("/") { Uri.encode(it) }
                    "https://archive.org/download/${Uri.encode(identifier)}/$encodedName"
                }
            }

            "web", "feed" -> track.playbackUri.takeIf {
                it.startsWith("http://") || it.startsWith("https://")
            }

            else -> track.playbackUri.takeIf {
                it.startsWith("http://") || it.startsWith("https://")
            }
        }
    }

    private fun albumLink(track: Track): String? {
        val key = track.albumKey.orEmpty()
        val source = key.substringBefore('|', "")
        val id = key.substringAfter('|', "").trim()
        val direct = when (source) {
            "ytmusic" -> if (id.isBlank()) null else {
                if (id.startsWith("OLAK5uy_") || id.startsWith("PL")) {
                    "https://music.youtube.com/playlist?list=${Uri.encode(id)}"
                } else {
                    "https://music.youtube.com/browse/${Uri.encode(id)}"
                }
            }

            "yandex" -> id.takeIf { it.isNotBlank() }
                ?.let { "https://music.yandex.ru/album/${Uri.encode(it)}" }

            "monochrome" -> id.takeIf { it.isNotBlank() }
                ?.let { "https://tidal.com/browse/album/${Uri.encode(it)}" }

            "itunes" -> id.takeIf { it.isNotBlank() }
                ?.let { "https://music.apple.com/us/album/${Uri.encode(it)}" }

            "archive" -> id.takeIf { it.isNotBlank() }
                ?.let { "https://archive.org/details/${Uri.encode(it)}" }

            else -> null
        }
        if (direct != null) return direct

        val album = track.album?.takeIf { it.isNotBlank() } ?: return null
        return searchLink(
            sourceId = track.sourceId,
            query = listOf(track.displayArtist, album).filter { it.isNotBlank() }.joinToString(" "),
            albumSearch = true,
        )
    }

    private fun artistLink(track: Track): String? {
        val artist = track.artist.takeIf { it.isNotBlank() } ?: return null

        if (track.sourceId == "soundcloud") {
            val permalink = track.playbackUri.removePrefix("sc://").trim()
            val user = permalink
                .removePrefix("https://")
                .removePrefix("http://")
                .substringAfter("soundcloud.com/", "")
                .substringBefore('/')
                .substringBefore('?')
            if (user.isNotBlank()) return "https://soundcloud.com/${Uri.encode(user)}"
        }

        return searchLink(track.sourceId, artist)
    }

    private fun searchLink(
        sourceId: String,
        query: String,
        albumSearch: Boolean = false,
    ): String? {
        if (query.isBlank()) return null
        val encoded = Uri.encode(query)
        return when (sourceId) {
            "ytmusic" -> "https://music.youtube.com/search?q=$encoded"
            "soundcloud" -> if (albumSearch) {
                "https://soundcloud.com/search/albums?q=$encoded"
            } else {
                "https://soundcloud.com/search/people?q=$encoded"
            }
            "yandex" -> "https://music.yandex.ru/search?text=$encoded"
            "monochrome" -> "https://tidal.com/search?q=$encoded"
            "itunes" -> "https://music.apple.com/us/search?term=$encoded"
            "audius" -> "https://audius.co/search?q=$encoded"
            "archive" -> "https://archive.org/search?query=$encoded"
            else -> null
        }
    }
}
