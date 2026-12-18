package app.fotobunker.signin

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

enum class ServerAddressError { EMPTY, MALFORMED, INSECURE_HTTP }

sealed interface ServerAddressResult {
    data class Valid(
        val url: String,
    ) : ServerAddressResult

    data class Invalid(
        val error: ServerAddressError,
    ) : ServerAddressResult
}

// The hosts the debug build may reach over plain http; the same two as in its network security config.
private val localHttpHosts = setOf("localhost", "10.0.2.2")

/**
 * Turns what the person typed into a server URL: adds `https://`, trims spaces and trailing slashes, and
 * refuses `http://` except for the local hosts when [allowLocalHttp] is set (debug builds).
 */
fun parseServerAddress(
    input: String,
    allowLocalHttp: Boolean,
): ServerAddressResult {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return ServerAddressResult.Invalid(ServerAddressError.EMPTY)
    val hasScheme = "://" in trimmed
    val url = (if (hasScheme) trimmed else "https://$trimmed").toHttpUrlOrNull()
    if (url == null || url.query != null || url.fragment != null) return ServerAddressResult.Invalid(ServerAddressError.MALFORMED)
    if (!url.isHttps && !(allowLocalHttp && url.host in localHttpHosts)) {
        return ServerAddressResult.Invalid(ServerAddressError.INSECURE_HTTP)
    }
    return ServerAddressResult.Valid(url.toString().trimEnd('/'))
}
