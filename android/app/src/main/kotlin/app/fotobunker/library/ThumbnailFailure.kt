package app.fotobunker.library

import kotlin.math.min

/** What to do with a thumbnail that did not load. */
sealed interface ThumbnailFailure {
    /** The server is still building it: ask again after [delayMillis]. */
    data class RetryLater(
        val delayMillis: Long,
    ) : ThumbnailFailure

    /** The server could not build it and never will: show the static "no preview" tile. */
    data object NoPreview : ThumbnailFailure

    /** Anything else, or too many tries: keep the placeholder; a pull to refresh tries again. */
    data object Unavailable : ThumbnailFailure
}

private const val MAX_ATTEMPTS = 8
private const val FIRST_BACKOFF_MILLIS = 2_000L
private const val MAX_DELAY_MILLIS = 60_000L

/**
 * Decides from the answer to `GET /media/{id}/thumb`. A 404 with `Retry-After` is `derivative_not_ready`, one
 * without is `derivative_failed`. Retries wait for the longer of the server's hint and a doubling backoff, so
 * a slow server is never asked in a tight loop.
 */
fun thumbnailFailure(
    statusCode: Int?,
    retryAfter: String?,
    attempt: Int,
): ThumbnailFailure =
    when {
        statusCode != 404 -> ThumbnailFailure.Unavailable
        retryAfter == null -> ThumbnailFailure.NoPreview
        attempt >= MAX_ATTEMPTS -> ThumbnailFailure.Unavailable
        else -> {
            val hinted = (retryAfter.trim().toLongOrNull() ?: 0L).coerceAtLeast(0L) * 1_000L
            val backoff = FIRST_BACKOFF_MILLIS shl min(attempt, MAX_ATTEMPTS)
            ThumbnailFailure.RetryLater(min(maxOf(hinted, backoff), MAX_DELAY_MILLIS))
        }
    }
