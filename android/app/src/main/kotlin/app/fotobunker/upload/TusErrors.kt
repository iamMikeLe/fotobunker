package app.fotobunker.upload

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** The server will never accept this file (too large, wrong type, failed a check): do not retry. */
class UploadRefused(
    val status: Int,
    val reason: FailureReason,
    message: String,
) : Exception(message)

/** The server or the network did not answer well: try again later. */
class UploadUnavailable(
    message: String,
    cause: Throwable?,
) : Exception(message, cause)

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
    val message = messageOf(body) ?: "The server answered $status"
    val retryable = status >= HTTP_SERVER_ERROR || status in setOf(HTTP_UNAUTHORIZED, HTTP_REQUEST_TIMEOUT, HTTP_TOO_MANY_REQUESTS)
    return when {
        retryable -> UploadUnavailable(message, null)
        status == HTTP_TOO_LARGE -> UploadRefused(status, FailureReason.TOO_LARGE, message)
        status == HTTP_UNSUPPORTED -> UploadRefused(status, FailureReason.UNSUPPORTED, message)
        else -> UploadRefused(status, FailureReason.REJECTED, message)
    }
}

private fun messageOf(body: String): String? =
    try {
        (Json.parseToJsonElement(body) as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
    } catch (error: kotlinx.serialization.SerializationException) {
        null // not the JSON error shape, for example a proxy's error page
    } catch (error: IllegalArgumentException) {
        null
    }
