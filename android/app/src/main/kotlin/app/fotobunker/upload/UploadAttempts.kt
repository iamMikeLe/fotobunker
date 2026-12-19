package app.fotobunker.upload

/**
 * What a failed attempt says about the item. The lookup (`GET /media/check`, asked at the start of every attempt) is
 * the only health check of the server:
 *
 * 1. [SERVER_UNAVAILABLE]: the lookup gives no usable answer, for any reason (no answer, any status that is not a valid
 *    answer, including every 3xx and 4xx, or an unreadable body). The run stops with `Result.retry()` and nobody
 *    loses an attempt. A lookup never refuses an item.
 * 2. [ITEM_FAILED]: the lookup worked and the upload then failed for any reason that is not a real refusal of the
 *    file: any 5xx (502, 503 and 504 too), 401, 408, 429, an answer that cannot be read, a dropped connection, a
 *    kept file that disappeared. The run goes on with the next item, also after a dropped connection: when the
 *    server or the network is really gone, the next item's lookup says so and rule 1 stops the run there.
 *
 * Charging an attempt (see [UploadQueueLoop]): in a row of failures with no success in between, the first
 * chargeable failure loses one attempt, and three failures in a row stop the run. A dropped connection whose
 * confirmed offset is further than at any earlier attempt ([UploadItem.furthestOffset]) is not chargeable and
 * restarts the count (an item has at most 1 attempt then), but it counts towards the three in a row.
 *
 * Progress restarts the count on the first upload address only. [UploadItem.furthestOffset] is kept when a new
 * address replaces a lost one, so an upload that the server loses every time ends at the limit instead of
 * restarting for ever. The price is an upload that is legitimately started again (the server forgets uploads after a
 * day): until it passes the offset it had reached, its drops are charged, so a very flaky connection can fail it
 * earlier than it would have failed before the expiry. The count is the only thing that always ends, so it wins.
 */
internal enum class Setback {
    SERVER_UNAVAILABLE,
    ITEM_FAILED,
}

/** An item that goes back to the queue after a failure, and whether that cost it an attempt. */
internal class Requeued(
    val item: UploadItem,
    val charged: Boolean,
)

/**
 * The item after a failed upload: queued again, or failed for good at [UploadProcessor.MAX_ATTEMPTS].
 * [confirmedOffset] is the furthest offset the server confirmed in this attempt, [droppedConnection] whether the
 * connection was lost, and [chargeAvailable] whether the row of failures it belongs to has not lost an attempt yet.
 */
internal fun UploadItem.afterFailure(
    confirmedOffset: Long,
    droppedConnection: Boolean,
    chargeAvailable: Boolean,
): Requeued {
    val advanced = droppedConnection && confirmedOffset > furthestOffset
    val charged = chargeAvailable && !advanced
    val count =
        when {
            advanced -> minOf(attempts, 1)
            charged -> attempts + 1
            else -> attempts
        }
    val kept = copy(attempts = count, furthestOffset = maxOf(furthestOffset, confirmedOffset))
    val next =
        if (count >= UploadProcessor.MAX_ATTEMPTS) {
            kept.copy(failure = FailureReason.TOO_MANY_RETRIES).moveTo(UploadStatus.FAILED)
        } else {
            kept.copy(status = UploadStatus.QUEUED, progress = 0f)
        }
    return Requeued(next, charged)
}
