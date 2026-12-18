package app.fotobunker.upload

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/** Finds new photos and videos in the camera folder through `MediaStore` and queues them. */
class CameraBackup(
    private val context: Context,
    private val queue: UploadQueue,
    private val settings: UploadSettingsStore,
) {
    /** Queues what was added since the last scan. Returns how many new items were queued. */
    suspend fun scan(): Int {
        val since = settings.backupWatermark()
        var newest = since
        val found = mutableListOf<QueuedCandidate>()
        for (collection in listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)) {
            newest = maxOf(newest, collect(collection, since, found))
        }
        val added = queue.enqueueDescribed(found)
        settings.setBackupWatermark(newest)
        return added
    }

    private fun collect(
        collection: Uri,
        since: Long,
        into: MutableList<QueuedCandidate>,
    ): Long {
        var newest = since
        val columns =
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_ADDED,
            )
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.DATE_ADDED} > ?"
        val arguments = arrayOf("$CAMERA_FOLDER%", since.toString())
        try {
            val order = "${MediaStore.MediaColumns.DATE_ADDED} ASC"
            context.contentResolver.query(collection, columns, selection, arguments, order)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val uri = ContentUris.withAppendedId(collection, cursor.getLong(0)).toString()
                    val mime = cursor.getString(2) ?: continue
                    into += QueuedCandidate(uri, MediaDescription(cursor.getString(1) ?: "file", mime, cursor.getLong(3)))
                    newest = maxOf(newest, cursor.getLong(4))
                }
            }
        } catch (error: SecurityException) {
            // Photo access was taken away: nothing is queued, and the screen asks for it again.
        }
        return newest
    }

    companion object {
        /** The folder every phone camera app writes to. */
        const val CAMERA_FOLDER = "DCIM/Camera/"
    }
}

/** Runs the camera-folder scan, then makes sure the upload worker is going. */
@HiltWorker
class CameraBackupWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val backup: CameraBackup,
        private val settings: UploadSettingsStore,
        private val scheduler: UploadScheduler,
    ) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            if (!settings.current().autoBackup) return Result.success()
            backup.scan()
            scheduler.schedule()
            return Result.success()
        }
    }
