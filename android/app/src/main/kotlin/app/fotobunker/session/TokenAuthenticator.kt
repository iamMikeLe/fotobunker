package app.fotobunker.session

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.generated.api.AuthApi
import app.fotobunker.api.generated.model.RefreshRequest
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/**
 * Refreshes the access token when a call gets 401, then retries it once.
 *
 * The server revokes the whole session when a refresh token is used twice, so refreshes run one at a
 * time: a call that finds the stored token already replaced just retries with it. A rejected refresh, or
 * a retry that still gets 401, signs the person out. A network failure during the refresh keeps the
 * session and fails only that call.
 */
class TokenAuthenticator(
    private val store: SessionStore,
    private val plainFactory: ApiClientFactory,
) : Authenticator {
    private val lock = Any()

    override fun authenticate(
        route: Route?,
        response: Response,
    ): Request? {
        val failedToken = response.request.header("Authorization")?.removePrefix("Bearer ") ?: return null
        synchronized(lock) {
            val session = runBlocking { store.current() } ?: return null
            if (response.priorResponse != null) {
                runBlocking { store.clear() }
                return null
            }
            if (session.accessToken != failedToken) return response.request.withToken(session.accessToken)
            val refreshed = refresh(session) ?: return null
            return response.request.withToken(refreshed.accessToken)
        }
    }

    private fun refresh(session: Session): Session? {
        val api = plainFactory.create(session.serverUrl, AuthApi::class.java)
        val reply =
            try {
                runBlocking { api.refreshSession(RefreshRequest(session.refreshToken)) }
            } catch (error: SerializationException) {
                return null // not a Fotobunker answer (a proxy error page, say): fail this call, keep the session
            }
        val tokens = reply.body()
        if (!reply.isSuccessful || tokens == null) {
            // Only a refusal ends the session; a server error may pass, so the session stays.
            if (reply.code() in REFUSED_CODES) runBlocking { store.clear() }
            return null
        }
        val renewed = Session(session.serverUrl, tokens.accessToken, tokens.refreshToken, tokens.userId, tokens.role)
        runBlocking { store.save(renewed) }
        return renewed
    }

    private fun Request.withToken(token: String) = newBuilder().header("Authorization", "Bearer $token").build()

    private companion object {
        val REFUSED_CODES = 400..403
    }
}
