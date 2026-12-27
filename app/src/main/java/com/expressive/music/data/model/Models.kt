package com.expressive.music.data.model

import kotlinx.serialization.Serializable

/**
 * Единая модель трека, независимо от источника:
 * локальный файл, веб-страница, архив, радио, подкаст.
 */
@Serializable
data class Track(
    val id: String,
    val title: String,
    val artist: String = "",
    val album: String? = null,
    val albumKey: String? = null,
    val durationMs: Long? = null,
    val artworkUri: String? = null,
    val playbackUri: String,
    val sourceId: String,
    val sourceName: String,
    val trackNumber: Int? = null,
    val year: String? = null,
    val isLocal: Boolean = false,
    val isLive: Boolean = false,
    /** Трек является видеозаписью: в окне плеера показываем видео, а не обложку. */
    val isVideo: Boolean = false,
    /** ID исполнителя внутри источника, если источник его отдал. */
    val artistId: String? = null,
    /** Полная версия недоступна без подписки источника (например, SoundCloud Go+). */
    val isPreview: Boolean = false,
    /** Исходная lazy-ссылка источника до подстановки прямого потока. */
    val sourcePlaybackUri: String? = null,
) {
    val displayArtist: String
        get() = artist.ifBlank { "Неизвестный исполнитель" }

    val displayAlbum: String
        get() = album?.takeIf { it.isNotBlank() } ?: "Без альбома"

    /** Ключ для текстов песен, истории и обложек. */
    val lyricsKey: String
        get() = TrackKeys.of(artist, title)
}

@Serializable
data class Album(
    val key: String,
    val title: String,
    val artist: String,
    val artworkUri: String? = null,
    val trackCount: Int = 0,
    val year: Int? = null,
    val sourceId: String = SOURCE_LOCAL,
    val sourceName: String = "",
) {
    companion object {
        const val SOURCE_LOCAL = "local"
        fun localKey(albumId: Long) = "local:$albumId"
    }
}

data class Artist(
    val name: String,
    val trackCount: Int = 0,
    val artworkUri: String? = null,
    val sourceId: String = "",
    val sourceName: String = "",
    /** Идентификатор артиста внутри конкретного источника. */
    val id: String? = null,
) {
    /**
     * Ключ навигации `sourceId|id`. Для старых/смешанных результатов
     * возвращается имя — тогда экран исполнителя работает в режиме мультипоиска.
     */
    val key: String
        get() = when {
            sourceId.isBlank() -> name
            !id.isNullOrBlank() -> "$sourceId|$id"
            else -> "$sourceId|name:$name"
        }
}

/** Данные исполнителя, загруженные напрямую через API конкретного источника. */
data class ArtistCatalog(
    val name: String? = null,
    val artworkUri: String? = null,
    val tracks: List<Track> = emptyList(),
    val albums: List<Album> = emptyList(),
)

data class Playlist(
    val id: Long,
    val name: String,
    val createdAt: Long,
    val trackCount: Int,
    val artworkUri: String? = null,
)

data class LyricLine(val timeMs: Long, val text: String)

data class Lyrics(
    val plain: String?,
    val synced: List<LyricLine>,
    val source: String,
) {
    val isSynced: Boolean get() = synced.isNotEmpty()

    val text: String
        get() = when {
            synced.isNotEmpty() -> synced.joinToString("\n") { it.text }
            else -> plain.orEmpty()
        }

    fun indexAt(positionMs: Long): Int {
        if (synced.isEmpty()) return -1
        var result = -1
        for (i in synced.indices) {
            if (synced[i].timeMs <= positionMs) result = i else break
        }
        return result
    }

    companion object {
        val EMPTY = Lyrics(null, emptyList(), "none")
    }
}

/** Результат поиска по одному источнику. */
data class SearchGroup(
    val sourceId: String,
    val sourceTitle: String,
    val tracks: List<Track>,
    val error: String? = null,
) {
    val isEmpty: Boolean get() = tracks.isEmpty() && error == null
}

object TrackKeys {
    fun of(artist: String, title: String): String =
        normalize("$artist|$title")

    fun normalize(value: String): String = value
        .lowercase()
        .replace(Regex("[\\s\\u00A0]+"), " ")
        .trim()
}
