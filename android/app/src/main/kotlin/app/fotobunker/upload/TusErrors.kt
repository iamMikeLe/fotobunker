package app.fotobunker.upload

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException

/** The server will never accept this file (too large, wrong type, failed a check): do not retry. */
class UploadRefused(
    val status: Int,
    val reason: FailureReason,
    message: String,
    /** The server's error code, for example `checksum_mismatch`. */
    val code: String? = null,
) : Exception(message) {
    /** The bytes the server received are not the bytes that were hashed: the file changed on the phone. */
    val isChangedFile: Boolean get() = code == "checksum_mismatch" || code == "size_mismatch"
}

/**
 * The server or the network did not answer well: try again later. [status] is the HTTP status of an error answer,
 * null when there was no answer or it could not be read. What it means for the item is decided by the queue
 * (see `Setback`), not by the status.
 */
class UploadUnavailable(
    message: String,
    cause: Throwable?,
    val status: Int? = null,
) : Exception(message, cause) {
    /** No answer came at all (offline, reset, timed out). */
    val connectionLost: Boolean get() = cause is IOException
}

private const val HTTP_REDIRECT_FIRST = 300
private const val HTTP_REDIRECT_LAST = 399
private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_REQUEST_TIMEOUT = 408
private const val HTTP_TOO_LARGE = 413
private const val HTTP_UNSUPPORTED = 415
private const val HTTP_TOO_MANY_REQUESTS = 429
private const val HTTP_SERVER_ERROR = 500

/** Turns an error answer (`{code, message}` JSON) into the exception that says what to do next. */
internal fun failureFor(
    status: Int,
    body: String,
): Exception {
    val message = fieldOf(body, "message") ?: "The server answered $status"
    val code = fieldOf(body, "code")
    // A redirect is not the server's answer about the file (a Wi-Fi sign-in page, say): try again later.
    val retryable =
        status in HTTP_REDIRECT_FIRST..HTTP_REDIRECT_LAST ||
            status >= HTTP_SERVER_ERROR ||
            status in setOf(HTTP_UNAUTHORIZED, HTTP_REQUEST_TIMEOUT, HTTP_TOO_MANY_REQUESTS)
    return when {
        retryable -> UploadUnavailable(message, null, status)
        status == HTTP_TOO_LARGE -> UploadRefused(status, FailureReason.TOO_LARGE, message, code)
        status == HTTP_UNSUPPORTED -> UploadRefused(status, FailureReason.UNSUPPORTED, message, code)
        else -> UploadRefused(status, FailureReason.REJECTED, message, code)
    }
}

private fun fieldOf(
    body: String,
    name: String,
): String? =
    try {
        (Json.parseToJsonElement(body) as? JsonObject)?.get(name)?.jsonPrimitive?.contentOrNull
    } catch (error: kotlinx.serialization.SerializationException) {
        null // not the JSON error shape, for example a proxy's error page
    } catch (error: IllegalArgumentException) {
        null
    }
