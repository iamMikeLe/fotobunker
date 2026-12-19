package app.fotobunker.upload

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.fotobunker.session.Account
import app.fotobunker.session.SessionStore
import app.fotobunker.session.account
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch

/**
 * Uploads what is queued, one item at a time, as a foreground service of type data transfer so it keeps
 * running with the screen off. Android 15 limits such a service to six hours in 24; WorkManager then stops
 * this worker and starts it again, and every item resumes from the server's offset.
 */
@HiltWorker
class UploadWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val queue: UploadDao,
        private val processor: UploadProcessor,
        private val settings: UploadSettingsStore,
        private val conditions: DeviceConditions,
        private val notifications: UploadNotifications,
        private val scheduler: UploadScheduler,
        private val sessions: SessionStore,
        private val guard: UploadItemGuard,
        private val cleanup: OptimisedFileCleanup,
    ) : CoroutineWorker(context, params) {
        @OptIn(FlowPreview::class)
        override suspend fun doWork(): Result {
            // Signed out: the items stay queued. The worker only serves the account it started for.
            val account = sessions.current()?.account ?: return Result.success()
            queue.requeueInterrupted()
            cleanup.removeUnused()
            showNotification(0, 0, 0f)
            return coroutineScope {
                val progressWatcher =
                    launch {
                        combine(queue.observeVisible(0), queue.observeFinishedCount(), queue.observeTotalCount(), ::Triple)
                            .sample(NOTIFICATION_MILLIS)
                            .collect { (unfinished, finished, total) ->
                                val running = unfinished.firstOrNull { it.status.isActive }
                                showNotification(finished, total, running?.progress ?: 0f)
                            }
                    }
                try {
                    runQueue(account)
                } catch (error: CancellationException) {
                    // The reason tells a lost constraint apart from the Android 15 data-transfer time limit.
                    val reason = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) stopReason else "unknown"
                    Log.i(TAG, "Upload worker stopped, reason $reason")
                    throw error
                } finally {
                    progressWatcher.cancel()
                }
            }
        }

        private suspend fun runQueue(account: Account): Result {
            val loop =
                UploadQueueLoop(
                    queue,
                    videosAllowed = { !settings.current().chargingOnlyForVideos || conditions.isCharging() },
                ) { item, countAttempt -> UploadItemRun(sessions, guard, processor::process).run(account, item, countAttempt) }
            return when (loop.run()) {
                QueueEnd.AccountGone -> Result.success() // another account, or none: this worker's account is gone
                QueueEnd.RetryLater -> Result.retry()
                QueueEnd.Finished -> {
                    // What is left are videos waiting for the charger: ask for a worker that runs only while charging.
                    scheduler.schedule()
                    Result.success()
                }
            }
        }

        private suspend fun showNotification(
            done: Int,
            total: Int,
            current: Float,
        ) {
            try {
                setForeground(notifications.foregroundInfo(done, total, current))
            } catch (error: IllegalStateException) {
                // The system does not let this start a foreground service right now; it still uploads as a normal job.
            } catch (error: SecurityException) {
                // The foreground service permission is missing: same.
            }
        }

        private companion object {
            const val NOTIFICATION_MILLIS = 1000L
            const val TAG = "UploadWorker"
        }
    }
