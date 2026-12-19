package app.fotobunker.upload

enum class QueueEnd {
    /** Nothing is left to do for now. */
    Finished,

    /** Items are left that need another try, or the server cannot be used: ask for the worker again later. */
    RetryLater,

    /** The account the worker started for is gone. */
    AccountGone,
}

/**
 * Goes through the waiting items, oldest first. An item that failed is left for a later run and the loop goes on with
 * the next, so one failing file cannot hold up the rest. The loop stops when the server cannot be used or the connection
 * dropped (the items behind would only fail the same way), and after [MAX_FAILURES_IN_A_ROW] failures with no success in
 * between, which is probably the server (a full disk, say) and keeps optimised videos from piling up in the cache.
 * Only the first failure of such a row counts as an attempt (see [Setback]).
 */
class UploadQueueLoop(
    private val queue: UploadDao,
    private val videosAllowed: suspend () -> Boolean,
    /** Processes one item, counting an attempt only when asked to; null when the account is gone. */
    private val process: suspend (item: UploadItem, countAttempt: Boolean) -> ProcessOutcome?,
) {
    suspend fun run(): QueueEnd {
        // Items go by id, so those added during the run are reached, and one that failed is not tried again in it.
        var afterId = 0L
        var failuresInARow = 0
        var anyFailed = false
        while (true) {
            val item = queue.next(videosAllowed(), afterId) ?: break
            when (process(item, failuresInARow == 0)) {
                null -> return QueueEnd.AccountGone
                ProcessOutcome.ServerUnavailable, ProcessOutcome.ConnectionDropped -> return QueueEnd.RetryLater
                ProcessOutcome.ItemFailed -> {
                    afterId = item.id
                    anyFailed = true
                    if (++failuresInARow >= MAX_FAILURES_IN_A_ROW) return QueueEnd.RetryLater
                }
                ProcessOutcome.Finished -> failuresInARow = 0
            }
        }
        return if (anyFailed) QueueEnd.RetryLater else QueueEnd.Finished
    }

    private companion object {
        const val MAX_FAILURES_IN_A_ROW = 3
    }
}
