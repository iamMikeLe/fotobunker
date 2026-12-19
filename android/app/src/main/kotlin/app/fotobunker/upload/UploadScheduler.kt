package app.fotobunker.upload

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Starts the upload worker. There is one unique piece of work, so only one item uploads at a time. It runs on
 * Wi-Fi (or any network when the person allows it), and, when only videos are left and the person wants
 * them to wait for the charger, only while charging.
 */
class UploadScheduler(
    private val workManager: WorkManager,
    private val queue: UploadDao,
    private val settings: UploadSettingsStore,
) {
    /** Makes sure a worker will run for what is waiting. Safe to call at any time. [keepEnqueued] leaves waiting work as it is. */
    suspend fun schedule(keepEnqueued: Boolean = false) {
        if (queue.waitingCount() == 0) return
        val rules = settings.current()
        val onlyVideosLeft = queue.waitingPhotoCount() == 0
        val constraints =
            Constraints
                .Builder()
                .setRequiredNetworkType(if (rules.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresCharging(rules.chargingOnlyForVideos && onlyVideosLeft)
                .build()
        val request =
            OneTimeWorkRequestBuilder<UploadWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                .build()
        val existing = workManager.getWorkInfosForUniqueWorkFlow(UPLOAD_WORK).first()
        // A worker that is running loops over the queue; the new request waits behind it so no item is missed.
        // One that is only waiting (for the charger, say) is replaced, so new photos do not wait with it.
        when {
            existing.any { it.state == WorkInfo.State.BLOCKED } -> Unit
            existing.any { it.state == WorkInfo.State.RUNNING } ->
                workManager.enqueueUniqueWork(UPLOAD_WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
            // At an app start or a sign-in, work that is already waiting keeps its place and its backoff.
            keepEnqueued && existing.any { it.state == WorkInfo.State.ENQUEUED } -> Unit
            else -> workManager.enqueueUniqueWork(UPLOAD_WORK, ExistingWorkPolicy.REPLACE, request)
        }
    }

    /** Turns the hourly look at the camera folders on or off. */
    fun setBackupScan(
        enabled: Boolean,
        keepExisting: Boolean = false,
    ) {
        if (!enabled) {
            workManager.cancelUniqueWork(BACKUP_WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<CameraBackupWorker>(BACKUP_INTERVAL_HOURS, TimeUnit.HOURS).build()
        workManager.enqueueUniquePeriodicWork(
            BACKUP_WORK,
            if (keepExisting) ExistingPeriodicWorkPolicy.KEEP else ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
        // And once now, so a new setting shows its first results without waiting an hour.
        workManager.enqueueUniqueWork(BACKUP_NOW_WORK, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<CameraBackupWorker>().build())
    }

    /** Starts the work again for the signed-in account without disturbing work that is already scheduled. */
    suspend fun resume() {
        if (settings.current().autoBackup) setBackupScan(true, keepExisting = true)
        schedule(keepEnqueued = true)
    }

    /** Stops the upload worker and the camera scans. */
    fun cancelAll() {
        listOf(UPLOAD_WORK, BACKUP_WORK, BACKUP_NOW_WORK).forEach(workManager::cancelUniqueWork)
    }

    private companion object {
        const val UPLOAD_WORK = "upload-queue"
        const val BACKUP_WORK = "camera-backup"
        const val BACKUP_NOW_WORK = "camera-backup-now"
        const val BACKOFF_SECONDS = 30L
        const val BACKUP_INTERVAL_HOURS = 1L
    }
}
