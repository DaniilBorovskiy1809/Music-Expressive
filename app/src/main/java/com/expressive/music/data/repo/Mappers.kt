package com.expressive.music.data.repo

import com.expressive.music.data.db.DownloadEntity
import com.expressive.music.data.db.PlaylistEntity
import com.expressive.music.data.db.SavedTrackEntity
import com.expressive.music.data.model.Track

object Mappers {

    fun SavedTrackEntity.toDomain(): Track = Track(
        id = id,
        title = title,
        artist = artist,
        album = album,
        albumKey = albumKey,
        durationMs = durationMs,
        artworkUri = artworkUri,
        playbackUri = playbackUri,
        sourceId = sourceId,
        sourceName = sourceName,
        artistId = artistId,
        isVideo = isVideo,
        trackNumber = trackNumber,
        year = year,
        isLocal = isLocal,
        isLive = isLive,
    )

    fun Track.toEntity(): SavedTrackEntity = SavedTrackEntity(
        id = id,
        title = title,
        artist = artist,
        album = album,
        albumKey = albumKey,
        artworkUri = artworkUri,
        playbackUri = playbackUri,
        sourceId = sourceId,
        sourceName = sourceName,
        artistId = artistId,
        isVideo = isVideo,
        durationMs = durationMs,
        trackNumber = trackNumber,
        year = year,
        isLocal = isLocal,
        isLive = isLive,
    )

    fun PlaylistEntity.toDomain(trackCount: Int, artworkUri: String?) = com.expressive.music.data.model.Playlist(
        id = id,
        name = name,
        createdAt = createdAt,
        trackCount = trackCount,
        artworkUri = artworkUri,
    )

    fun DownloadEntity.isFinished(): Boolean = status == DownloadEntity.STATUS_DONE
}
