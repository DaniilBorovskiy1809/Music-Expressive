package com.expressive.music.data.repo

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.expressive.music.data.db.DownloadEntity
import com.expressive.music.data.db.MusicDatabase
import com.expressive.music.data.model.Track
import com.expressive.music.download.DownloadWorker
import kotlinx.coroutines.flow.Flow

/**
 * Очередь загрузок: офлайн-копии треков попадают в Music/Expressive
 * и сразу видны в медиатеке устройства.
 */
class DownloadRepository(
    private val context: Context,
    private val db: MusicDatabase,
) {

    private val workManager: WorkManager get() = WorkManager.getInstance(context)

    fun observe(): Flow<List<DownloadEntity>> = db.downloads().observeAll()

    suspend fun statusOf(trackId: String): DownloadEntity? = db.downloads().byId(trackId)

    suspend fun isDownloaded(trackId: String): Boolean =
        db.downloads().byId(trackId)?.status == DownloadEntity.STATUS_DONE

    suspend fun enqueue(track: Track) {
        val existing = db.downloads().byId(track.id)
        if (existing?.status == DownloadEntity.STATUS_DONE) return

        db.downloads().upsert(
            DownloadEntity(
                trackId = track.id,
                title = track.title,
                artist = track.artist,
                album = track.album,
                status = DownloadEntity.STATUS_QUEUED,
                artworkUri = track.artworkUri,
                localUri = existing?.localUri,
            )
        )

        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(
                workDataOf(
                    DownloadWorker.KEY_TRACK_ID to track.id,
                    DownloadWorker.KEY_URL to track.playbackUri,
                    DownloadWorker.KEY_TITLE to track.title,
                    DownloadWorker.KEY_ARTIST to track.artist,
                    DownloadWorker.KEY_ALBUM to track.album,
                    DownloadWorker.KEY_ARTWORK to track.artworkUri,
                    DownloadWorker.KEY_LYRICS_KEY to track.lyricsKey,
                    DownloadWorker.KEY_IS_LOCAL to track.isLocal,
                )
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .addTag(TAG)
            .build()

        workManager.enqueueUniqueWork(uniqueName(track.id), ExistingWorkPolicy.REPLACE, request)
    }

    suspend fun remove(trackId: String) {
        val entity = db.downloads().byId(trackId)
        workManager.cancelUniqueWork(uniqueName(trackId))
        entity?.localUri?.let { uri ->
            runCatching {
                val parsed = android.net.Uri.parse(uri)
                context.contentResolver.delete(parsed, null, null)
            }
        }
        db.downloads().delete(trackId)
    }

    fun cancel(trackId: String) {
        workManager.cancelUniqueWork(uniqueName(trackId))
    }

    private fun uniqueName(trackId: String) = "download:$trackId"

    companion object {
        const val TAG = "expressive-downloads"
    }
}
