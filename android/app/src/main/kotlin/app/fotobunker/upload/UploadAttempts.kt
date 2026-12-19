package app.fotobunker.upload

/**
 * What an attempt that did not finish says about the item, and so what the queue does next. Whether the server can be
 * used at all is told from the answer to the check on the server (the lookup) of the same attempt:
 *
 * - [SERVER_UNAVAILABLE]: the server cannot be used now. Any failure of the lookup (no connection, a 5xx, a 401 after the
 *   token refresh, 408, 429, an answer that cannot be read), and from the upload 401, 408, 429, 502, 503 and 504.
 *   The run stops and no item loses an attempt, so an outage never fails the queue.
 * - [CONNECTION_DROPPED]: the lookup worked and the connection dropped during the upload. The run stops. The attempt
 *   counts, unless the server's confirmed offset is further than at any earlier attempt ([UploadItem.furthestOffset]):
 *   then the count starts again at 1, so a long upload over a flaky connection that really advances never fails.
 * - [ITEM_FAILED]: the lookup worked and the upload failed in another way (another 5xx, an answer that cannot be read) or
 *   the kept file disappeared. The attempt counts and the run goes on with the next item.
 *
 * In a run only the first failure of a row of failures counts (see [UploadQueueLoop]): an item at the front that
 * keeps failing reaches [UploadProcessor.MAX_ATTEMPTS], and items behind it are not charged for a fault that is
 * probably the server's, a full disk for instance. Nothing blocks for good.
 */
internal enum class Setback(
    val outcome: ProcessOutcome,
) {
    SERVER_UNAVAILABLE(ProcessOutcome.ServerUnavailable),
    CONNECTION_DROPPED(ProcessOutcome.ConnectionDropped),
    ITEM_FAILED(ProcessOutcome.ItemFailed),
    ;

    companion object {
        /** What an error from the upload says; [lookupWorked] is false when the error came from the check on the server. */
        fun of(
            error: UploadUnavailable,
            lookupWorked: Boolean,
        ): Setback =
            when {
                !lookupWorked || error.serverBusy -> SERVER_UNAVAILABLE
                error.connectionLost -> CONNECTION_DROPPED
                else -> ITEM_FAILED
            }
    }
}

/**
 * The item after [setback]: queued again with its attempt counted (when [countAttempt]) or failed for good after
 * [UploadProcessor.MAX_ATTEMPTS]. [confirmedOffset] is the furthest offset the server confirmed in this attempt.
 */
internal fun UploadItem.afterSetback(
    setback: Setback,
    confirmedOffset: Long,
    countAttempt: Boolean,
): UploadItem {
    val advanced = setback == Setback.CONNECTION_DROPPED && confirmedOffset > furthestOffset
    val count =
        when {
            setback == Setback.SERVER_UNAVAILABLE || !countAttempt -> if (advanced) minOf(attempts, 1) else attempts
            advanced -> 1
            else -> attempts + 1
        }
    val kept = copy(attempts = count, furthestOffset = maxOf(furthestOffset, confirmedOffset))
    return if (count >= UploadProcessor.MAX_ATTEMPTS) {
        kept.copy(failure = FailureReason.TOO_MANY_RETRIES).moveTo(UploadStatus.FAILED)
    } else {
        kept.copy(status = UploadStatus.QUEUED, progress = 0f)
    }
}
