package app.fotobunker.upload

enum class QueueEnd {
    /** Nothing is left to do for now. */
    Finished,

    /** Items are left that need another try, or the connection is down: ask for the worker again later. */
    RetryLater,

    /** The account the worker started for is gone. */
    AccountGone,
}

/**
 * Goes through the waiting items, oldest first. An item that failed (its request, not the connection) is left for a
 * later run and the loop goes on with the next, so one failing file cannot hold up the rest. When the connection is
 * down the loop stops at once instead of using up the attempts of every item behind.
 */
class UploadQueueLoop(
    private val queue: UploadDao,
    private val videosAllowed: suspend () -> Boolean,
    /** Processes one item; null when the account is gone. */
    private val process: suspend (UploadItem) -> ProcessOutcome?,
) {
    suspend fun run(): QueueEnd {
        val failedThisRun = mutableListOf<Long>()
        while (true) {
            val item = queue.next(videosAllowed(), failedThisRun) ?: break
            when (process(item)) {
                null -> return QueueEnd.AccountGone
                ProcessOutcome.NoConnection -> return QueueEnd.RetryLater
                ProcessOutcome.RetryLater -> failedThisRun += item.id
                ProcessOutcome.Finished -> Unit
            }
        }
        return if (failedThisRun.isEmpty()) QueueEnd.Finished else QueueEnd.RetryLater
    }
}
