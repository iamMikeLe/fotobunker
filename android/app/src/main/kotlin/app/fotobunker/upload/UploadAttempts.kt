package app.fotobunker.upload

/**
 * The item after an attempt ended because the server or the network was not available: queued again with its
 * attempt counted, or failed for good after [UploadProcessor.MAX_ATTEMPTS].
 *
 * The count starts again at 1 only when the attempt really moved the upload on: the connection was lost (no
 * answer at all) and the offset the server confirmed is further than at any earlier attempt ([furthestOffset]).
 * That keeps a long upload over a flaky connection alive, however many times it drops, while it advances.
 * Everything else counts: a server that answers with an error (a 5xx, say) however many bytes it took first,
 * and a connection that drops again at a point it already reached. The furthest offset only grows, so progress
 * cannot be counted twice for the same bytes, and an item the server keeps refusing always reaches the limit.
 */
internal fun UploadItem.afterUnavailable(
    error: UploadUnavailable,
    confirmedOffset: Long,
): UploadItem {
    val advanced = error.connectionLost && confirmedOffset > furthestOffset
    val count = if (advanced) 1 else attempts + 1
    val furthest = maxOf(furthestOffset, confirmedOffset)
    return if (count >= UploadProcessor.MAX_ATTEMPTS) {
        copy(attempts = count, furthestOffset = furthest, failure = FailureReason.TOO_MANY_RETRIES).moveTo(UploadStatus.FAILED)
    } else {
        copy(attempts = count, furthestOffset = furthest, status = UploadStatus.QUEUED, progress = 0f)
    }
}
