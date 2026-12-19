package app.fotobunker.session

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Response
import java.io.IOException

private const val UNAUTHORIZED = 401
private const val PEEK_LIMIT_BYTES = 4096L

/**
 * True only for the Fotobunker server's own refusal: status 401 with its error shape (`code` and `message`)
 * and the code `unauthorized`. A proxy's 401 or 403, a sign-in page or any other answer is not one.
 */
internal fun Response.isServerRefusal(json: Json): Boolean {
    if (code != UNAUTHORIZED) return false
    val text =
        try {
            peekBody(PEEK_LIMIT_BYTES).string()
        } catch (_: IOException) {
            return false
        }
    val body =
        try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (_: SerializationException) {
            null
        } ?: return false
    val code = body["code"] as? JsonPrimitive
    val message = body["message"] as? JsonPrimitive
    return code?.isString == true && code.content == "unauthorized" && message?.isString == true
}
