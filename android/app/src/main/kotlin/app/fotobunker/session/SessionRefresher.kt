package app.fotobunker.session

import app.fotobunker.api.generated.model.RefreshRequest
import app.fotobunker.api.generated.model.TokenPair
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException

/**
 * Renews the access token, one refresh at a time.
 *
 * The server revokes the whole session when a refresh token is used twice, so every caller (the
 * authenticator, sign-out) goes through the same lock: a caller that finds the stored token already
 * replaced just uses it. The call is a plain blocking OkHttp call, not a queued one, so it never waits
 * for a free slot in the client's dispatcher while the calls that need it are holding them all.
 */
class SessionRefresher(
    private val store: SessionStore,
    private val client: OkHttpClient,
    private val json: Json,
) {
    private val lock = Any()

    /**
     * Returns the session to retry with after a call using [failedToken] got 401, or null when there is
     * none. A refusal from the server (400 to 403) signs out; a network failure throws, and the session
     * stays; so does a server error or an answer that is not a Fotobunker one.
     */
    fun refreshAfterFailure(failedToken: String): Session? =
        synchronized(lock) {
            val session = runBlocking { store.current() } ?: return null
            if (session.accessToken != failedToken) return session
            val request =
                Request
                    .Builder()
                    .url(
                        session.serverUrl
                            .toHttpUrl()
                            .newBuilder()
                            .addPathSegments("api/v1/auth/refresh")
                            .build(),
                    ).post(
                        json
                            .encodeToString(RefreshRequest.serializer(), RefreshRequest(session.refreshToken))
                            .toRequestBody(JSON),
                    ).build()
            client.newCall(request).execute().use { reply ->
                if (reply.code in REFUSED_CODES) {
                    runBlocking { store.clear() }
                    return null
                }
                if (!reply.isSuccessful) return null
                val tokens =
                    try {
                        json.decodeFromString(TokenPair.serializer(), reply.body.string())
                    } catch (error: SerializationException) {
                        return null // a proxy error page, say: fail this call, keep the session
                    }
                val renewed = Session(session.serverUrl, tokens.accessToken, tokens.refreshToken, tokens.userId, tokens.role)
                try {
                    runBlocking { store.save(renewed) }
                } catch (error: IOException) {
                    return abandon()
                } catch (error: GeneralSecurityException) {
                    return abandon()
                } catch (error: ProviderException) {
                    return abandon()
                }
                renewed
            }
        }

    // The new tokens could not be stored and the old refresh token is spent, so the session is over.
    private fun abandon(): Session? {
        runBlocking { store.clear() }
        return null
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        val REFUSED_CODES = 400..403
    }
}
