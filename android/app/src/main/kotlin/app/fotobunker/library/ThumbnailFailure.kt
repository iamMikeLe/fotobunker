package app.fotobunker.library

import okhttp3.Interceptor
import okhttp3.Response
import kotlin.math.min

/** What to do with a thumbnail that did not load. */
sealed interface ThumbnailFailure {
    /** The server is still building it: ask again after [delayMillis]. */
    data class RetryLater(
        val delayMillis: Long,
    ) : ThumbnailFailure

    /** The server could not build it and never will: show the static "no preview" tile. */
    data object NoPreview : ThumbnailFailure

    /** The server could not be reached, or had a hiccup: keep the placeholder; a pull to refresh tries again. */
    data object Transient : ThumbnailFailure

    /** The item is gone, access was refused or the retries ran out: keep the placeholder and stop asking. */
    data object Unavailable : ThumbnailFailure
}

private const val MAX_ATTEMPTS = 8
private const val FIRST_BACKOFF_MILLIS = 2_000L
private const val MAX_DELAY_MILLIS = 60_000L
private const val SERVER_ERROR = 500

/**
 * Decides from the answer to `GET /media/{id}/thumb`, using the error [errorCode] of the JSON body. Retries wait
 * for the longer of the server's `Retry-After` and a doubling backoff, so a slow server is never asked in a tight
 * loop. Without a code (an older server) a 404 with `Retry-After` counts as not ready and one without as failed.
 */
fun thumbnailFailure(
    statusCode: Int?,
    errorCode: String?,
    retryAfter: String?,
    attempt: Int,
): ThumbnailFailure =
    when {
        statusCode == null || statusCode >= SERVER_ERROR -> ThumbnailFailure.Transient
        statusCode != 404 -> ThumbnailFailure.Unavailable
        errorCode == "derivative_failed" -> ThumbnailFailure.NoPreview
        errorCode == "derivative_not_ready" || (errorCode == null && retryAfter != null) -> retryLater(retryAfter, attempt)
        errorCode == null -> ThumbnailFailure.NoPreview
        else -> ThumbnailFailure.Unavailable
    }

private fun retryLater(
    retryAfter: String?,
    attempt: Int,
): ThumbnailFailure {
    if (attempt >= MAX_ATTEMPTS) return ThumbnailFailure.Unavailable
    val hinted = (retryAfter?.trim()?.toLongOrNull() ?: 0L).coerceAtLeast(0L) * 1_000L
    val backoff = FIRST_BACKOFF_MILLIS shl min(attempt, MAX_ATTEMPTS)
    return ThumbnailFailure.RetryLater(min(maxOf(hinted, backoff), MAX_DELAY_MILLIS))
}

const val ERROR_CODE_HEADER = "X-Error-Code"

private val errorCodePattern = Regex("\"code\"\\s*:\\s*\"([a-z_]+)\"")
private const val PEEK_BYTES = 1_024L

/**
 * Coil closes an error body before the app sees the failure, so the `code` of the server's JSON error is copied
 * into the [ERROR_CODE_HEADER] header, which survives. The body itself stays readable.
 */
class ErrorCodeInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.isSuccessful || response.code == NOT_MODIFIED) return response
        val code = errorCodePattern.find(response.peekBody(PEEK_BYTES).string())?.groupValues?.get(1) ?: return response
        return response.newBuilder().header(ERROR_CODE_HEADER, code).build()
    }

    private companion object {
        const val NOT_MODIFIED = 304
    }
}
