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
import androidx.work.await
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

enum class EnqueueDecision { Skip, Append, Replace }

/** A request that is already there: its [state], whether it only runs while charging, and whether it waits for a retry. */
data class ExistingRequest(
    val state: WorkInfo.State,
    val needsCharger: Boolean,
    val inBackoff: Boolean = false,
)

fun WorkInfo.asRequest() =
    ExistingRequest(
        state,
        constraints.requiresCharging(),
        inBackoff =
            state == WorkInfo.State.ENQUEUED && runAttemptCount > 0,
    )

/**
 * What to do with a new upload request, which [needsCharger] when only videos are left, given the work already there.
 * Work that is running is never stopped, and there is never a second worker beside it: it goes through the queue by
 * id and reaches the new items, and when it ends it looks once more (see [UploadQueueLoop]). So the new request is
 * only placed behind it, unless a request is already behind it. Work that only waits (for the charger, or for a
 * retry, with a request behind it) is replaced, so new photos do not wait with it. [keepEnqueued] (an app start or a
 * sign-in) leaves work that waits for a start condition (the network, the charger) as it is, but not work that waits
 * for a retry, whose delay can grow to hours, and not a request that needs the charger when the new one does not.
 */
fun decideEnqueue(
    existing: List<ExistingRequest>,
    needsCharger: Boolean,
    keepEnqueued: Boolean,
): EnqueueDecision =
    when {
        existing.any { it.state == WorkInfo.State.RUNNING } ->
            if (existing.any { it.state == WorkInfo.State.BLOCKED }) EnqueueDecision.Skip else EnqueueDecision.Append
        keepEnqueued &&
            existing.any {
                it.state == WorkInfo.State.ENQUEUED && !it.inBackoff && (needsCharger || !it.needsCharger)
            } -> EnqueueDecision.Skip
        else -> EnqueueDecision.Replace
    }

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
        val needsCharger = rules.chargingOnlyForVideos && queue.waitingPhotoCount() == 0
        val constraints =
            Constraints
                .Builder()
                .setRequiredNetworkType(if (rules.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresCharging(needsCharger)
                .build()
        val request =
            OneTimeWorkRequestBuilder<UploadWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_SECONDS, TimeUnit.SECONDS)
                .build()
        val existing = workManager.getWorkInfosForUniqueWorkFlow(UPLOAD_WORK).first().map { it.asRequest() }
        // A worker that is running loops over the queue; the new request waits behind it so no item is missed.
        when (decideEnqueue(existing, needsCharger, keepEnqueued)) {
            EnqueueDecision.Skip -> Unit
            EnqueueDecision.Append -> workManager.enqueueUniqueWork(UPLOAD_WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
            EnqueueDecision.Replace -> workManager.enqueueUniqueWork(UPLOAD_WORK, ExistingWorkPolicy.REPLACE, request)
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
    suspend fun cancelAll() {
        // Awaited, so work enqueued right afterwards does not see the cancelled work as still waiting.
        listOf(UPLOAD_WORK, BACKUP_WORK, BACKUP_NOW_WORK).forEach { workManager.cancelUniqueWork(it).await() }
    }

    private companion object {
        const val UPLOAD_WORK = "upload-queue"
        const val BACKUP_WORK = "camera-backup"
        const val BACKUP_NOW_WORK = "camera-backup-now"
        const val BACKOFF_SECONDS = 30L
        const val BACKUP_INTERVAL_HOURS = 1L
    }
}
