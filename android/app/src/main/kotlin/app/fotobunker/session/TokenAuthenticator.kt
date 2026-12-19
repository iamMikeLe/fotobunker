package app.fotobunker.session

import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/**
 * Refreshes the access token when a call gets 401, then retries it once (see [SessionRefresher]).
 * A call is only retried with a session of the account it was made with. A retry that still gets the server's own 401
 * signs that account out; a 401 from something else leaves the session as it is.
 */
class TokenAuthenticator(
    private val refresher: SessionRefresher,
) : Authenticator {
    override fun authenticate(
        route: Route?,
        response: Response,
    ): Request? {
        val failedToken = response.request.header("Authorization")?.removePrefix("Bearer ") ?: return null
        val account = response.request.tag(Account::class.java) ?: return null
        if (response.priorResponse?.code == HTTP_UNAUTHORIZED) {
            if (refresher.isRefusal(response)) refresher.signOutIfCurrent(account, failedToken)
            return null
        }
        val session = refresher.refreshAfterFailure(failedToken, account) ?: return null
        return response.request
            .newBuilder()
            .header("Authorization", "Bearer ${session.accessToken}")
            .build()
    }

    private companion object {
        const val HTTP_UNAUTHORIZED = 401
    }
}
