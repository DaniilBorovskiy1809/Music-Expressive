package com.expressive.music.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.expressive.music.data.model.Track
import com.expressive.music.data.net.Http

/** Перевод трека в MediaItem и обратно (включая очередь). */
object TrackCodec {

    private const val EXTRA_TRACK = "expressive.track"

    fun encode(track: Track): String = Http.json.encodeToString(Track.serializer(), track)

    fun decode(raw: String?): Track? = raw?.let { text ->
        runCatching { Http.json.decodeFromString(Track.serializer(), text) }.getOrNull()
    }

    fun fromMediaItem(item: MediaItem): Track? {
        val extra = item.mediaMetadata.extras?.getString(EXTRA_TRACK)
        decode(extra)?.let { return it }
        val metadata = item.mediaMetadata
        val uri = item.localConfiguration?.uri?.toString() ?: return null
        return Track(
            id = item.mediaId,
            title = metadata.title?.toString() ?: "Без названия",
            artist = metadata.artist?.toString().orEmpty(),
            album = metadata.albumTitle?.toString(),
            durationMs = null,
            artworkUri = metadata.artworkUri?.toString(),
            playbackUri = uri,
            sourceId = "unknown",
            sourceName = "—",
        )
    }

    fun toMediaItem(track: Track): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setAlbumArtist(track.artist)
            .setArtworkUri(track.artworkUri?.let(Uri::parse))
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(Bundle().apply { putString(EXTRA_TRACK, encode(track)) })
            .build()

        return MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(track.playbackUri)
            .setMimeType(mimeTypeFor(track.playbackUri))
            .setMediaMetadata(metadata)
            .build()
    }

    fun mimeTypeFor(url: String): String? {
        val path = url.substringBefore('?').lowercase()
        return when {
            path.endsWith(".mp3") -> "audio/mpeg"
            path.endsWith(".m4a") || path.endsWith(".mp4") -> "audio/mp4"
            path.endsWith(".aac") -> "audio/aac"
            path.endsWith(".ogg") || path.endsWith(".oga") || path.endsWith(".opus") -> "audio/ogg"
            path.endsWith(".flac") -> "audio/flac"
            path.endsWith(".wav") -> "audio/wav"
            path.endsWith(".webm") -> "audio/webm"
            path.endsWith(".m3u8") -> "application/vnd.apple.mpegurl"
            path.endsWith(".mpd") -> "application/dash+xml"
            else -> null
        }
    }
}
