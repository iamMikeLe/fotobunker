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
        val found = mutableListOf<QueuedCandidate>()
        val newest = mutableMapOf<String, Long>()
        for ((name, collection) in COLLECTIONS) {
            newest[name] = collect(collection, settings.backupWatermark(name), found)
        }
        val added = queue.enqueueDescribed(found)
        newest.forEach { (name, id) -> settings.setBackupWatermark(name, id) }
        return added
    }

    // New files get a higher id than older ones, so the highest id seen is an exact bookmark: unlike a
    // timestamp, files added in the same second are not missed.
    private fun collect(
        collection: Uri,
        afterId: Long,
        into: MutableList<QueuedCandidate>,
    ): Long {
        var newest = afterId
        val columns =
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.SIZE,
            )
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns._ID} > ?"
        val arguments = arrayOf("$CAMERA_FOLDER%", afterId.toString())
        try {
            context.contentResolver.query(collection, columns, selection, arguments, "${MediaStore.MediaColumns._ID} ASC")?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val mime = cursor.getString(2) ?: continue
                    into +=
                        QueuedCandidate(
                            ContentUris.withAppendedId(collection, id).toString(),
                            MediaDescription(cursor.getString(1) ?: "file", mime, cursor.getLong(3)),
                        )
                    newest = maxOf(newest, id)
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
        private val COLLECTIONS =
            mapOf("images" to MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "video" to MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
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
