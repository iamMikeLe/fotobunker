package app.fotobunker.upload

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Stands in for the upload worker: runs until the test lets it end, and counts how many run at once. */
class HoldingWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val now = running.incrementAndGet()
        peak.updateAndGet { maxOf(it, now) }
        try {
            while (!release.get()) delay(POLL_MILLIS)
        } finally {
            running.decrementAndGet()
        }
        return Result.success()
    }

    companion object {
        val release = AtomicBoolean(false)
        val running = AtomicInteger(0)
        val peak = AtomicInteger(0)
        private const val POLL_MILLIS = 20L
    }
}

// Instrumented tests run on dex, which does not allow spaces in names, so these are camelCase.
class UploadSchedulerWorkTest {
    private val unique = "upload-queue-test"
    private lateinit var workManager: WorkManager

    @Before
    fun start() {
        workManager = WorkManager.getInstance(ApplicationProvider.getApplicationContext<Context>())
        HoldingWorker.release.set(false)
        HoldingWorker.running.set(0)
        HoldingWorker.peak.set(0)
        runBlocking { workManager.cancelUniqueWork(unique).await() }
    }

    @After
    fun stop() {
        HoldingWorker.release.set(true)
        runBlocking { workManager.cancelUniqueWork(unique).await() }
    }

    private fun request(needsCharger: Boolean) =
        OneTimeWorkRequestBuilder<HoldingWorker>()
            .setConstraints(Constraints.Builder().setRequiresCharging(needsCharger).build())
            .build()

    private suspend fun infos() = workManager.getWorkInfosForUniqueWorkFlow(unique).first()

    private suspend fun waitFor(condition: (List<WorkInfo>) -> Boolean): List<WorkInfo> =
        withTimeout(WAIT_MILLIS) {
            var current = infos()
            while (!condition(current)) {
                delay(POLL_MILLIS)
                current = infos()
            }
            current
        }

    @Test
    fun aChargerOnlyRequestBehindRunningWorkIsReplacedWithoutTheRunningWorkStopping() =
        runBlocking {
            workManager.enqueueUniqueWork(unique, ExistingWorkPolicy.APPEND_OR_REPLACE, request(needsCharger = false))
            val started = waitFor { list -> list.any { it.state == WorkInfo.State.RUNNING } }
            val runningId = started.single { it.state == WorkInfo.State.RUNNING }.id
            // The state the scheduler meets: only videos were left, so the request behind the worker needs the charger.
            workManager.enqueueUniqueWork(unique, ExistingWorkPolicy.APPEND_OR_REPLACE, request(needsCharger = true))
            val existing = waitFor { list -> list.any { it.state == WorkInfo.State.BLOCKED } }.map { it.asRequest() }

            workManager.enqueueUpload(EnqueueDecision.ReplaceBlocked, unique, request(needsCharger = false), existing)

            val after = waitFor { list -> list.count { it.state == WorkInfo.State.BLOCKED } == 1 }
            val blocked = after.single { it.state == WorkInfo.State.BLOCKED }
            assertEquals(false, blocked.constraints.requiresCharging())
            assertEquals(WorkInfo.State.RUNNING, after.single { it.id == runningId }.state)
            // Letting the first worker end starts the new request, and never two at once.
            HoldingWorker.release.set(true)
            waitFor { list -> list.any { it.state == WorkInfo.State.SUCCEEDED && it.id != runningId } }
            assertTrue(HoldingWorker.peak.get() == 1)
        }

    private companion object {
        const val WAIT_MILLIS = 20_000L
        const val POLL_MILLIS = 50L
    }
}
