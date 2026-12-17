package app.fotobunker.session

import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/**
 * Refreshes the access token when a call gets 401, then retries it once (see [SessionRefresher]).
 * A retry that still gets 401 signs the person out.
 */
class TokenAuthenticator(
    private val store: SessionStore,
    private val refresher: SessionRefresher,
) : Authenticator {
    override fun authenticate(
        route: Route?,
        response: Response,
    ): Request? {
        val failedToken = response.request.header("Authorization")?.removePrefix("Bearer ") ?: return null
        if (response.priorResponse?.code == HTTP_UNAUTHORIZED) {
            runBlocking { store.clear() }
            return null
        }
        val session = refresher.refreshAfterFailure(failedToken) ?: return null
        return response.request
            .newBuilder()
            .header("Authorization", "Bearer ${session.accessToken}")
            .build()
    }

    private companion object {
        const val HTTP_UNAUTHORIZED = 401
    }
}
