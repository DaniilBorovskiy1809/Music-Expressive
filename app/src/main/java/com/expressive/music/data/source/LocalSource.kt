package com.expressive.music.data.source

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import com.expressive.music.data.model.Album
import com.expressive.music.data.model.Artist
import com.expressive.music.data.model.Track
import com.expressive.music.data.model.TrackKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Источник «Устройство»: аудио из MediaStore и из папок, выбранных
 * пользователем через SAF. Папки индексируются рекурсивно и группируются
 * по исполнителю и альбому так же, как обычные локальные файлы.
 */
class LocalSource(
    private val context: Context,
    private val isEnabled: () -> Boolean = { false },
    private val folderUris: () -> Set<String> = { emptySet() },
    private val foldersOnly: () -> Boolean = { false },
) : MusicSource {

    override val id: String = "local"
    override val title: String = "Устройство"

    override val isAvailable: Boolean
        get() = if (foldersOnly()) {
            folderUris().isNotEmpty()
        } else {
            folderUris().isNotEmpty() || (isEnabled() && hasPermission())
        }

    fun hasPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun mediaStoreAllowed(): Boolean = isEnabled() && hasPermission() && !foldersOnly()

    fun hasFolders(): Boolean = folderUris().isNotEmpty()

    private val projection = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.ALBUM_ID,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.TRACK,
        MediaStore.Audio.Media.YEAR,
        MediaStore.Audio.Media.DATE_ADDED,
        MediaStore.Audio.Media.SIZE,
        MediaStore.Audio.Media.MIME_TYPE,
        MediaStore.Audio.Media.DATA,
    )

    private val selection = "${MediaStore.Audio.Media.MIME_TYPE} LIKE ?"
    private val selectionArgs = arrayOf("audio/%")
    private val sortOrder = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"

    private val folderLock = Any()

    @Volatile
    private var folderCache: Pair<Set<String>, List<Track>> = emptySet<String>() to emptyList()

    /** Сбрасывает кэш после добавления/удаления папки. */
    fun invalidateFolders() {
        synchronized(folderLock) { folderCache = emptySet<String>() to emptyList() }
    }

    override suspend fun search(query: String, limit: Int): List<Track> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val like = "%${query.trim()}%"
        val media = if (mediaStoreAllowed()) {
            load(
                selection = "$selection AND (${MediaStore.Audio.Media.TITLE} LIKE ? OR " +
                    "${MediaStore.Audio.Media.ARTIST} LIKE ? OR ${MediaStore.Audio.Media.ALBUM} LIKE ?)",
                selectionArgs = selectionArgs + arrayOf(like, like, like),
                limit = limit,
            )
        } else {
            emptyList()
        }
        val needle = TrackKeys.normalize(query)
        val folders = folderTracks().filter { track ->
            TrackKeys.normalize(track.title).contains(needle) ||
                TrackKeys.normalize(track.artist).contains(needle) ||
                TrackKeys.normalize(track.album.orEmpty()).contains(needle)
        }
        dedupe(media + folders).take(limit)
    }

    override suspend fun resolveUrl(url: String): List<Track> = emptyList()

    override suspend fun searchAlbums(query: String, limit: Int): List<Album> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            val tracks = all(limit = 5000)
            val q = query.trim().lowercase()
            buildAlbums(tracks)
                .filter { album ->
                    album.title.lowercase().contains(q) || album.artist.lowercase().contains(q)
                }
                .take(limit)
        }

    override suspend fun albumTracks(albumKey: String): List<Track> {
        val albumId = albumKey.removePrefix("local:").toLongOrNull()
        if (albumId != null && mediaStoreAllowed()) {
            val localItems = tracksOfAlbum(albumId)
            if (localItems.isNotEmpty()) return localItems
        }
        return all(limit = 5000).filter { track ->
            track.albumKey == albumKey ||
                (!track.album.isNullOrBlank() &&
                    syntheticAlbumKey(track.album, track.artist) == albumKey)
        }
    }

    suspend fun recent(limit: Int = 20): List<Track> = withContext(Dispatchers.IO) {
        val media = if (mediaStoreAllowed()) {
            load(orderBy = "${MediaStore.Audio.Media.DATE_ADDED} DESC", limit = limit)
        } else {
            emptyList()
        }
        dedupe(media + folderTracks()).take(limit)
    }

    suspend fun all(limit: Int = 5000): List<Track> = withContext(Dispatchers.IO) {
        val media = if (mediaStoreAllowed()) load(limit = limit) else emptyList()
        dedupe(media + folderTracks()).take(limit)
    }

    suspend fun byIds(ids: List<Long>): List<Track> = withContext(Dispatchers.IO) {
        if (!mediaStoreAllowed() || ids.isEmpty()) return@withContext emptyList()
        load(
            selection = "${MediaStore.Audio.Media._ID} IN (${ids.joinToString(",")})",
            selectionArgs = null,
            limit = ids.size,
        )
    }

    suspend fun tracksOfAlbum(albumId: Long): List<Track> = withContext(Dispatchers.IO) {
        if (!mediaStoreAllowed()) return@withContext emptyList()
        load(
            selection = "$selection AND ${MediaStore.Audio.Media.ALBUM_ID} = ?",
            selectionArgs = selectionArgs + albumId.toString(),
            limit = 2000,
            orderBy = "${MediaStore.Audio.Media.TRACK} ASC, ${MediaStore.Audio.Media.TITLE} ASC",
        )
    }

    /** Альбомы и артисты считаются по трекам — так корректно на всех версиях Android. */
    suspend fun library(limit: Int = 5000): List<Track> = all(limit)

    fun albumsOf(tracks: List<Track>): List<Album> = buildAlbums(tracks)

    fun artistsOf(tracks: List<Track>): List<Artist> = buildArtists(tracks)

    // -------------------------------------------------------------- папки SAF

    suspend fun folderTracks(forceRefresh: Boolean = false): List<Track> {
        val keys = folderUris()
        if (keys.isEmpty()) return emptyList()
        synchronized(folderLock) {
            if (!forceRefresh && folderCache.first == keys) return folderCache.second
        }
        val scanned = withContext(Dispatchers.IO) {
            keys.flatMap { value ->
                runCatching { scanTree(Uri.parse(value)) }.getOrDefault(emptyList())
            }.distinctBy { it.playbackUri }
        }
        synchronized(folderLock) { folderCache = keys to scanned }
        return scanned
    }

    private fun scanTree(uri: Uri): List<Track> {
        val root = runCatching { DocumentFile.fromTreeUri(context, uri) }.getOrNull() ?: return emptyList()
        val result = ArrayList<Track>()
        val queue = ArrayDeque<Pair<DocumentFile, Int>>()
        queue.add(root to 0)
        while (queue.isNotEmpty() && result.size < MAX_FOLDER_TRACKS) {
            val (dir, depth) = queue.removeFirst()
            if (depth > MAX_DEPTH) continue
            val children = runCatching { dir.listFiles() }.getOrDefault(emptyArray())
            for (file in children) {
                if (result.size >= MAX_FOLDER_TRACKS) break
                if (file.isDirectory) {
                    queue.add(file to depth + 1)
                } else if (isAudioFile(file)) {
                    readFolderTrack(file)?.let(result::add)
                }
            }
        }
        return result
    }

    private fun isAudioFile(file: DocumentFile): Boolean {
        if (file.type?.startsWith("audio/") == true) return true
        val ext = file.name?.substringAfterLast('.', "")?.lowercase().orEmpty()
        return ext in AUDIO_EXTENSIONS
    }

    private fun readFolderTrack(file: DocumentFile): Track? {
        val uri = file.uri
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
        } catch (_: Exception) {
            retriever.release()
            return null
        }
        return try {
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: file.name?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
                ?: "Без названия"
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.trim()
                ?.takeIf { it.isNotBlank() && it != "<unknown>" }
                ?: ""
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.trim()
                ?.takeIf { it.isNotBlank() && it != "<unknown>" }
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
            val year = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            val trackNumber = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                ?.substringBefore('/')
                ?.trim()
                ?.toIntOrNull()
                ?.takeIf { it > 0 }
            Track(
                id = "folder:${uri.toString().hashCode()}",
                title = title,
                artist = artist,
                album = album,
                albumKey = album?.let { syntheticAlbumKey(it, artist) },
                durationMs = duration?.takeIf { it > 0 },
                artworkUri = LocalAudioInspector.buildLocalArtUri(uri.toString()),
                playbackUri = uri.toString(),
                sourceId = id,
                sourceName = this@LocalSource.title,
                trackNumber = trackNumber,
                year = year,
                isLocal = true,
            )
        } finally {
            retriever.release()
        }
    }

    /** Убирает дубли между MediaStore и выбранной папкой. */
    private fun dedupe(tracks: List<Track>): List<Track> =
        tracks.distinctBy { track ->
            "${TrackKeys.normalize(track.artist)}|${TrackKeys.normalize(track.title)}|${track.durationMs ?: 0L}"
        }

    companion object {
        private const val MAX_DEPTH = 8
        private const val MAX_FOLDER_TRACKS = 5000

        private val AUDIO_EXTENSIONS = setOf(
            "mp3", "m4a", "aac", "flac", "ogg", "oga", "opus", "wav", "wma", "mp4", "webm",
        )

        fun syntheticAlbumKey(album: String, artist: String): String =
            "album:${TrackKeys.normalize(album)}::${TrackKeys.normalize(artist)}"

        fun buildAlbums(tracks: List<Track>): List<Album> =
            tracks.filter { !it.album.isNullOrBlank() }
                .groupBy { track ->
                    track.albumKey ?: syntheticAlbumKey(track.album.orEmpty(), track.artist)
                }
                .map { (key, items) ->
                    val first = items.first()
                    Album(
                        key = key,
                        title = first.album.orEmpty(),
                        artist = items.map { it.artist }.firstOrNull { it.isNotBlank() } ?: "—",
                        artworkUri = items.firstNotNullOfOrNull { it.artworkUri },
                        trackCount = items.size,
                        year = items.firstNotNullOfOrNull { it.year?.toIntOrNull() },
                        sourceId = first.sourceId,
                        sourceName = items.firstNotNullOfOrNull {
                            it.sourceName.takeIf(String::isNotBlank)
                        } ?: "Устройство",
                    )
                }
                .sortedBy { it.title.lowercase() }

        fun buildArtists(tracks: List<Track>): List<Artist> =
            tracks.filter { it.artist.isNotBlank() && it.artist != "<unknown>" }
                .groupBy { TrackKeys.normalize(it.artist) }
                .map { (_, items) ->
                    Artist(
                        name = items.first().artist,
                        trackCount = items.size,
                        artworkUri = items.firstNotNullOfOrNull { it.artworkUri },
                        sourceId = "local",
                        sourceName = "Устройство",
                        id = TrackKeys.normalize(items.first().artist),
                    )
                }
                .sortedBy { it.name.lowercase() }
    }

    // ------------------------------------------------------------------ query

    private fun load(
        selection: String? = null,
        selectionArgs: Array<String>? = null,
        limit: Int = Int.MAX_VALUE,
        orderBy: String? = sortOrder,
    ): List<Track> {
        val result = ArrayList<Track>()
        val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        context.contentResolver.query(
            uri,
            projection,
            selection,
            selectionArgs,
            orderBy,
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumIdIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val durationIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val trackIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val yearIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val mimeIdx = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
            val pathIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)

            while (cursor.moveToNext() && result.size < limit) {
                val mediaId = cursor.getLong(idIdx)
                val title = cursor.getString(titleIdx) ?: continue
                val artistRaw = cursor.getString(artistIdx)
                val artist = artistRaw?.takeIf { it != "<unknown>" && it.isNotBlank() } ?: ""
                val album = cursor.getString(albumIdx)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                val albumId = cursor.getLong(albumIdIdx)
                val duration = if (cursor.isNull(durationIdx)) null else cursor.getLong(durationIdx)
                val trackNo = if (cursor.isNull(trackIdx)) null else cursor.getInt(trackIdx) % 1000
                val year = if (cursor.isNull(yearIdx)) null else cursor.getString(yearIdx)
                val path = pathIdx.takeIf { it >= 0 }?.let { cursor.getString(it) }
                val mime = mimeIdx.takeIf { it >= 0 }?.let { cursor.getString(it) }

                val playbackUri = ContentUris.withAppendedId(uri, mediaId).toString()
                val artwork = LocalAudioInspector.buildLocalArtUri(
                    playbackUri = playbackUri,
                    albumId = albumId.takeIf { it > 0 },
                )

                result += Track(
                    id = "local:$mediaId",
                    title = title,
                    artist = artist,
                    album = album,
                    albumKey = albumId.takeIf { it > 0 }?.let { Album.localKey(it) },
                    durationMs = duration,
                    artworkUri = artwork,
                    playbackUri = playbackUri,
                    sourceId = id,
                    sourceName = this.title,
                    trackNumber = trackNo,
                    isLive = false,
                    year = year,
                    isLocal = true,
                )
            }
        }
        return result
    }
}
