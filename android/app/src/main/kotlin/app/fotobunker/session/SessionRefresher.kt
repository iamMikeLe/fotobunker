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
import okhttp3.Response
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
     * Forgets the stored session, but only when it is still [account]'s: a newer sign-in stays. With a
     * [failedToken] it must also still hold that token, so a session that already has newer tokens stays too.
     */
    fun signOutIfCurrent(
        account: Account,
        failedToken: String? = null,
    ) {
        synchronized(lock) {
            val session = runBlocking { store.current() } ?: return
            if (!session.account.sharesOriginAndUserWith(account)) return
            if (failedToken != null && session.accessToken != failedToken) return
            runBlocking { store.replaceIfCurrent(session, null) }
        }
    }

    /** Whether [response] is the server's own 401, as opposed to one from something in front of it. */
    fun isRefusal(response: Response): Boolean = response.isServerRefusal(json)

    /**
     * Returns the session to retry with after a call made for [account] using [failedToken] got 401, or null
     * when there is none, which includes a stored session of another account. Only the server's own
     * refusal (see [isServerRefusal]) signs out. A network failure throws and the session stays; so does any
     * other answer: a proxy's 401 or 403, a server error, an answer that is not a Fotobunker one.
     */
    fun refreshAfterFailure(
        failedToken: String,
        account: Account,
    ): Session? =
        synchronized(lock) {
            val session = runBlocking { store.current() } ?: return null
            if (!session.account.sharesOriginAndUserWith(account)) return null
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
                if (reply.isServerRefusal(json)) {
                    runBlocking { store.replaceIfCurrent(session, null) }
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
                    // Someone signed out or in while the server answered: their session stays as it is.
                    if (!runBlocking { store.replaceIfCurrent(session, renewed) }) return null
                } catch (error: IOException) {
                    return abandon(session)
                } catch (error: GeneralSecurityException) {
                    return abandon(session)
                } catch (error: ProviderException) {
                    return abandon(session)
                }
                renewed
            }
        }

    // The new tokens could not be stored and the old refresh token is spent, so the session is over.
    private fun abandon(session: Session): Session? = null.also { signOutIfCurrent(session.account) }

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}
