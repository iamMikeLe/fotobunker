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
 * Goes through the waiting items, oldest first, by id: items added during the run are reached and the size of the
 * queue never matters. An item that failed is left for a later run and the loop goes on with the next, also after a
 * dropped connection, so one failing file cannot hold up the rest. The rules are on [Setback]:
 *
 * - the run stops when the check on the server gives no usable answer, and nobody loses an attempt;
 * - in a row of failures with no success in between, the first chargeable one loses an attempt (the rest are asked
 *   not to), and three failures in a row stop the run: it is probably the server (a full disk, say), and it keeps
 *   optimised videos from piling up in the cache. An item at the front that keeps failing still reaches its limit.
 */
class UploadQueueLoop(
    private val queue: UploadDao,
    private val videosAllowed: suspend () -> Boolean,
    /**
     * Called when nothing is left and the run had no failure, to ask for the next request (videos that wait for the
     * charger, say). The queue is looked at again afterwards, so an item added meanwhile is not left to that request.
     */
    private val whenEmpty: suspend () -> Unit = {},
    /** Processes one item, charging an attempt only when asked to; null when the account is gone. */
    private val process: suspend (item: UploadItem, countAttempt: Boolean) -> ProcessOutcome?,
) {
    suspend fun run(): QueueEnd {
        var afterId = 0L
        var failuresInARow = 0
        var chargedInARow = false
        var anyFailed = false
        while (true) {
            val item = queue.next(videosAllowed(), afterId) ?: nextAfterAsking(afterId, anyFailed) ?: break
            val outcome = process(item, !chargedInARow)
            when (outcome) {
                null -> return QueueEnd.AccountGone
                ProcessOutcome.ServerUnavailable -> return QueueEnd.RetryLater
                ProcessOutcome.ItemFailed, ProcessOutcome.ItemFailedFree -> {
                    // Not tried again in this run; the items behind it are.
                    afterId = item.id
                    anyFailed = true
                    chargedInARow = chargedInARow || outcome == ProcessOutcome.ItemFailed
                    if (++failuresInARow >= MAX_FAILURES_IN_A_ROW) return QueueEnd.RetryLater
                }
                ProcessOutcome.Finished -> {
                    failuresInARow = 0
                    chargedInARow = false
                }
            }
        }
        return if (anyFailed) QueueEnd.RetryLater else QueueEnd.Finished
    }

    private suspend fun nextAfterAsking(
        afterId: Long,
        anyFailed: Boolean,
    ): UploadItem? {
        if (anyFailed) return null
        whenEmpty()
        return queue.next(videosAllowed(), afterId)
    }

    private companion object {
        const val MAX_FAILURES_IN_A_ROW = 3
    }
}
