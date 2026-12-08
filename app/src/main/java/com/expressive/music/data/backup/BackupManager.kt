package com.expressive.music.data.backup

import android.content.Context
import android.net.Uri
import com.expressive.music.data.db.FavoriteEntity
import com.expressive.music.data.db.MusicDatabase
import com.expressive.music.data.db.PlaylistEntity
import com.expressive.music.data.db.PlaylistTrackCrossRef
import com.expressive.music.data.db.SavedTrackEntity
import com.expressive.music.data.net.Http
import com.expressive.music.data.repo.PreferencesRepository
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

@Serializable
data class BackupTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val albumKey: String? = null,
    val artworkUri: String? = null,
    val playbackUri: String,
    val sourceId: String,
    val sourceName: String,
    val durationMs: Long? = null,
    val trackNumber: Int? = null,
    val year: String? = null,
    val isLocal: Boolean = false,
    val isLive: Boolean = false,
    val addedAt: Long = 0L,
)

@Serializable
data class BackupFavorite(val trackId: String, val addedAt: Long = 0L)

@Serializable
data class BackupPlaylist(val id: Long, val name: String, val createdAt: Long = 0L)

@Serializable
data class BackupPlaylistRef(val playlistId: Long, val trackId: String, val position: Int)

@Serializable
data class BackupPayload(
    val format: Int = 1,
    val createdAt: Long = System.currentTimeMillis(),
    val settings: Map<String, String> = emptyMap(),
    val tracks: List<BackupTrack> = emptyList(),
    val favorites: List<BackupFavorite> = emptyList(),
    val playlists: List<BackupPlaylist> = emptyList(),
    val playlistRefs: List<BackupPlaylistRef> = emptyList(),
)

data class BackupSummary(
    val tracks: Int,
    val playlists: Int,
    val favorites: Int,
)

/**
 * Резервная копия в формате ZIP + JSON. Файл совместим с ручным переносом:
 * внутри лежит backup.json, который можно inspect-ить без бинарных форматов.
 */
class BackupManager(
    private val context: Context,
    private val db: MusicDatabase,
    private val preferences: PreferencesRepository,
) {

    suspend fun exportTo(uri: Uri): BackupSummary = withContext(Dispatchers.IO) {
        val payload = buildPayload()
        val json = Http.json.encodeToString(payload)
        context.contentResolver.openOutputStream(uri, "w")?.use { output ->
            writeZip(output, json)
        } ?: error("Не удалось открыть файл для записи")
        preferences.setLastBackupAt(System.currentTimeMillis())
        summary(payload)
    }

    suspend fun importFrom(uri: Uri): BackupSummary = withContext(Dispatchers.IO) {
        val json = context.contentResolver.openInputStream(uri)?.use(::readZip)
            ?: error("Не удалось открыть резервную копию")
        val payload = Http.json.decodeFromString<BackupPayload>(json)
        require(payload.format == 1) { "Неподдерживаемый формат резервной копии" }

        db.favorites().clear()
        db.playlists().clearRefs()
        db.playlists().clearAll()

        db.savedTracks().upsertAll(payload.tracks.map { it.toEntity() })
        payload.favorites.forEach { db.favorites().add(FavoriteEntity(it.trackId, it.addedAt)) }
        payload.playlists.forEach {
            db.playlists().create(PlaylistEntity(id = it.id, name = it.name, createdAt = it.createdAt))
        }
        if (payload.playlistRefs.isNotEmpty()) {
            db.playlists().addTracks(
                payload.playlistRefs.map {
                    PlaylistTrackCrossRef(it.playlistId, it.trackId, it.position)
                }
            )
        }
        preferences.importSettingsSnapshot(payload.settings)
        preferences.setLastBackupAt(System.currentTimeMillis())
        summary(payload)
    }

    /** Автоматическая копия в приватную папку приложения, доступную через файловый менеджер. */
    suspend fun autoBackupIfDue(force: Boolean = false): File? = withContext(Dispatchers.IO) {
        val last = preferences.lastBackupAtOnce() ?: 0L
        if (!force && System.currentTimeMillis() - last < 24L * 60L * 60L * 1000L) return@withContext null
        val payload = buildPayload()
        val json = Http.json.encodeToString(payload)
        val dir = File(
            context.getExternalFilesDir(null) ?: context.filesDir,
            "backups",
        )
        if (!dir.exists()) dir.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        val file = File(dir, "Expressive-$stamp.zip")
        FileOutputStream(file).use { writeZip(it, json) }
        dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith("Expressive-") }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(3)
            ?.forEach { it.delete() }
        preferences.setLastBackupAt(System.currentTimeMillis())
        file
    }

    private suspend fun buildPayload(): BackupPayload = BackupPayload(
        settings = preferences.exportSettingsSnapshot(),
        tracks = db.savedTracks().getAll().map { it.toBackup() },
        favorites = db.favorites().getAll().map { BackupFavorite(it.trackId, it.addedAt) },
        playlists = db.playlists().getAll().map {
            BackupPlaylist(it.id, it.name, it.createdAt)
        },
        playlistRefs = db.playlists().allRefs().map {
            BackupPlaylistRef(it.playlistId, it.trackId, it.position)
        },
    )

    private fun summary(payload: BackupPayload) = BackupSummary(
        tracks = payload.tracks.size,
        playlists = payload.playlists.size,
        favorites = payload.favorites.size,
    )

    private fun writeZip(output: OutputStream, json: String) {
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("backup.json"))
            zip.write(json.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }

    private fun readZip(input: InputStream): String {
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == "backup.json") {
                    return zip.readBytes().toString(Charsets.UTF_8)
                }
                entry = zip.nextEntry
            }
        }
        error("В архиве нет backup.json")
    }

    private fun SavedTrackEntity.toBackup() = BackupTrack(
        id = id,
        title = title,
        artist = artist,
        album = album,
        albumKey = albumKey,
        artworkUri = artworkUri,
        playbackUri = playbackUri,
        sourceId = sourceId,
        sourceName = sourceName,
        durationMs = durationMs,
        trackNumber = trackNumber,
        year = year,
        isLocal = isLocal,
        isLive = isLive,
        addedAt = addedAt,
    )

    private fun BackupTrack.toEntity() = SavedTrackEntity(
        id = id,
        title = title,
        artist = artist,
        album = album,
        albumKey = albumKey,
        artworkUri = artworkUri,
        playbackUri = playbackUri,
        sourceId = sourceId,
        sourceName = sourceName,
        durationMs = durationMs,
        trackNumber = trackNumber,
        year = year,
        isLocal = isLocal,
        isLive = isLive,
        addedAt = if (addedAt > 0L) addedAt else System.currentTimeMillis(),
    )
}
