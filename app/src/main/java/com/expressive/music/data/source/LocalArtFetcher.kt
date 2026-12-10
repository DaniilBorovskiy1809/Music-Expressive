package com.expressive.music.data.source

import android.content.Context
import android.net.Uri
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import okio.Buffer

/**
 * Coil Fetcher для локальных аудио-обложек (`localart://`) и фолбэка
 * для MediaStore `content://media/external/audio/albumart/...`, который на
 * Android 10+ часто не читает обложки FLAC/OGG/Opus.
 */
class LocalArtFetcher(
    private val context: Context,
    private val data: Uri,
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        if (LocalAudioInspector.isLocalArtUri(data.toString())) {
            val (audioUri, albumId) = LocalAudioInspector.parseLocalArtUri(data)
            val file = LocalAudioInspector.getOrExtractCoverFile(context, audioUri, albumId)
                ?: return null
            val bytes = runCatching { file.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() }
                ?: return null
            return SourceResult(
                source = ImageSource(Buffer().write(bytes), context),
                mimeType = null,
                dataSource = DataSource.DISK,
            )
        }

        // Если это legacy MediaStore albumart URI: сначала пробуем стандартно,
        // при ошибке — ищем аудиофайл альбома и вытаскиваем встроенную обложку.
        val directBytes = runCatching {
            context.contentResolver.openInputStream(data)?.use { it.readBytes() }
        }.getOrNull()?.takeIf { it.isNotEmpty() }
        if (directBytes != null) {
            return SourceResult(
                source = ImageSource(Buffer().write(directBytes), context),
                mimeType = null,
                dataSource = DataSource.DISK,
            )
        }

        val (audioUri, albumId) = LocalAudioInspector.resolveAudioUriForAlbumArt(context, data)
        val file = LocalAudioInspector.getOrExtractCoverFile(context, audioUri, albumId)
            ?: return null
        val bytes = runCatching { file.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?: return null
        return SourceResult(
            source = ImageSource(Buffer().write(bytes), context),
            mimeType = null,
            dataSource = DataSource.DISK,
        )
    }

    class Factory(private val context: Context) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            val s = data.toString()
            val isLocalArt = LocalAudioInspector.isLocalArtUri(s)
            val isMediaStoreAlbumArt = data.scheme == "content" &&
                data.authority == "media" &&
                s.contains("/audio/albumart")
            return if (isLocalArt || isMediaStoreAlbumArt) {
                LocalArtFetcher(context.applicationContext, data)
            } else {
                null
            }
        }
    }
}
