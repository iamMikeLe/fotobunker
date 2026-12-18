package app.fotobunker.settings

import app.fotobunker.upload.UploadScheduler

/** Tells the upload workers that a backup rule changed. */
interface UploadRescheduler {
    /** Makes waiting uploads follow the new network and charging rules. */
    suspend fun rulesChanged()

    fun setBackupScan(enabled: Boolean)
}

class SchedulerUploadRescheduler(
    private val scheduler: UploadScheduler,
) : UploadRescheduler {
    override suspend fun rulesChanged() = scheduler.schedule()

    override fun setBackupScan(enabled: Boolean) = scheduler.setBackupScan(enabled)
}
