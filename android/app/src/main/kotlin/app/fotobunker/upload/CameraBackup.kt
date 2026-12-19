package app.fotobunker.upload

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.fotobunker.session.SessionStore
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
        val version = MediaStore.getVersion(context)
        val versionChanged = settings.backupVersion() != version
        val found = mutableListOf<QueuedCandidate>()
        val bookmarks = mutableMapOf<String, Long>()
        for ((name, collection) in COLLECTIONS) {
            val stored = BackupBookmark.forVersion(settings.backupVersion(), version, settings.backupWatermark(name))
            bookmarks[name] = collect(collection, stored, found)
        }
        val added = queue.enqueueDescribed(found)
        bookmarks.forEach { (name, id) -> settings.setBackupWatermark(name, id) }
        if (versionChanged) settings.setBackupVersion(version)
        return added
    }

    // New files get a higher id than older ones, so an id is an exact bookmark: unlike a timestamp, files
    // added in the same second are not missed. Files still being written (pending) are left for a later scan.
    private fun collect(
        collection: Uri,
        afterId: Long,
        into: MutableList<QueuedCandidate>,
    ): Long {
        val columns =
            arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.IS_PENDING,
                MediaStore.MediaColumns.DATE_MODIFIED,
            )
        val rows = mutableListOf<ScannedRow>()
        val files = mutableMapOf<Long, QueuedCandidate>()
        try {
            query(collection, columns, afterId)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val pending = cursor.getInt(4) != 0
                    rows += ScannedRow(id, pending, cursor.getLong(5))
                    val mime = cursor.getString(2) ?: continue
                    files[id] =
                        QueuedCandidate(
                            ContentUris.withAppendedId(collection, id).toString(),
                            MediaDescription(cursor.getString(1) ?: "file", mime, cursor.getLong(3)),
                        )
                }
            }
        } catch (error: SecurityException) {
            // Photo access was taken away: nothing is queued, and the screen asks for it again.
            return afterId
        }
        BackupBookmark.toQueue(rows).forEach { row -> files[row.id]?.let(into::add) }
        return BackupBookmark.next(afterId, rows, System.currentTimeMillis() / MILLIS_PER_SECOND)
    }

    // Files still being written (pending) are hidden unless the query asks for them; without them the bookmark
    // could jump over a file that finishes later. Android 10 has the older way to ask.
    private fun query(
        collection: Uri,
        columns: Array<String>,
        afterId: Long,
    ): Cursor? {
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns._ID} > ?"
        val arguments = arrayOf("$CAMERA_FOLDER%", afterId.toString())
        val order = "${MediaStore.MediaColumns._ID} ASC"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            @Suppress("DEPRECATION") // the only way to include pending files before Android 11
            val withPending = MediaStore.setIncludePending(collection)
            return context.contentResolver.query(withPending, columns, selection, arguments, order)
        }
        val bundle =
            Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arguments)
                putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, order)
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            }
        return context.contentResolver.query(collection, columns, bundle, null)
    }

    companion object {
        /** The folder every phone camera app writes to. */
        private const val MILLIS_PER_SECOND = 1000L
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
        private val sessions: SessionStore,
        private val queueLock: UploadQueueLock,
        private val scheduler: UploadScheduler,
    ) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            if (CameraBackupRun(settings, sessions, queueLock, backup::scan).run() != null) scheduler.schedule()
            return Result.success()
        }
    }

/**
 * One scan of the camera folder. The checks, the scan and its bookmark happen while holding the [UploadQueueLock], so a scan that
 * waited for an account change finds backup off or nobody signed in and queues nothing.
 */
class CameraBackupRun(
    private val settings: UploadSettingsStore,
    private val sessions: SessionStore,
    private val queueLock: UploadQueueLock,
    private val scan: suspend () -> Int,
) {
    /** How many items were queued, or null when no scan was made. */
    suspend fun run(): Int? =
        queueLock.hold {
            if (!settings.current().autoBackup || sessions.current() == null) null else scan()
        }
}
