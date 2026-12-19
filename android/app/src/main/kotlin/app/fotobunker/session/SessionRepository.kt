package app.fotobunker.session

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.generated.api.AuthApi
import app.fotobunker.api.generated.model.LoginRequest
import app.fotobunker.api.generated.model.LogoutRequest
import app.fotobunker.signin.ServerAddressError
import app.fotobunker.signin.ServerAddressResult
import app.fotobunker.signin.parseServerAddress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException

sealed interface SignInResult {
    data object Success : SignInResult

    sealed interface Failure : SignInResult

    data class InvalidAddress(
        val error: ServerAddressError,
    ) : Failure

    data object WrongCredentials : Failure

    data class RateLimited(
        val retryAfterSeconds: Int?,
    ) : Failure

    data object Unreachable : Failure

    data object StorageError : Failure

    data object ServerError : Failure
}

interface SessionRepository {
    val session: Flow<Session?>

    suspend fun signIn(
        serverAddress: String,
        username: String,
        password: String,
    ): SignInResult

    suspend fun signOut()
}

class ServerSessionRepository(
    private val store: SessionStore,
    private val plainFactory: ApiClientFactory,
    private val bearerFactory: ApiClientFactory,
    private val refresher: SessionRefresher,
    private val allowLocalHttp: Boolean,
    private val deviceName: String?,
    private val lastAccount: LastAccountStore,
    private val accountData: AccountData,
) : SessionRepository {
    override val session: Flow<Session?> = store.session

    override suspend fun signIn(
        serverAddress: String,
        username: String,
        password: String,
    ): SignInResult {
        val url =
            when (val parsed = parseServerAddress(serverAddress, allowLocalHttp)) {
                is ServerAddressResult.Invalid -> return SignInResult.InvalidAddress(parsed.error)
                is ServerAddressResult.Valid -> parsed.url
            }
        return try {
            val reply = plainFactory.create(url, AuthApi::class.java).login(LoginRequest(username, password, deviceName))
            val tokens = reply.body()
            when {
                reply.isSuccessful && tokens != null -> {
                    saveSession(Session(url, tokens.accessToken, tokens.refreshToken, tokens.userId, tokens.role))
                }
                reply.code() == HTTP_UNAUTHORIZED -> SignInResult.WrongCredentials
                reply.code() == HTTP_TOO_MANY_REQUESTS -> SignInResult.RateLimited(reply.headers()["Retry-After"]?.toIntOrNull())
                else -> SignInResult.ServerError
            }
        } catch (error: IOException) {
            SignInResult.Unreachable
        } catch (error: SerializationException) {
            SignInResult.ServerError // the address answered, but not like a Fotobunker server
        }
    }

    // The tokens could not be encrypted or written (a broken Keystore, a full disk): say so instead of crashing.
    // Another account than the last one starts clean, before its session can be seen by any worker.
    private suspend fun saveSession(session: Session): SignInResult {
        val account = session.account
        val sameAccount =
            try {
                val same = lastAccount.get() == account
                if (!same) {
                    // Forgotten first: if the process dies part-way, the next sign-in clears again.
                    lastAccount.clear()
                    store.clear()
                    accountData.clearForNewAccount()
                    lastAccount.set(account)
                }
                store.save(session)
                same
            } catch (error: IOException) {
                return SignInResult.StorageError
            } catch (error: GeneralSecurityException) {
                return SignInResult.StorageError
            } catch (error: ProviderException) {
                return SignInResult.StorageError
            }
        // The person is signed in now; work that cannot be resumed yet is picked up again when the app next starts.
        if (sameAccount) {
            try {
                accountData.resumeWork()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // Not a sign-in failure.
            }
        }
        return SignInResult.Success
    }

    /** Revokes the session on the server when it can, and always forgets it on this phone. */
    override suspend fun signOut() {
        accountData.stopWork()
        val session = store.current() ?: return
        try {
            withContext(Dispatchers.IO) { revoke(session) }
        } catch (error: IOException) {
            // Offline: the server session expires on its own.
        } finally {
            // Only the session that was signed out: one that signed in meanwhile stays.
            withContext(NonCancellable + Dispatchers.IO) { refresher.signOutIfCurrent(session.account) }
        }
    }

    // Logout needs a valid access token. If it has expired, renew it once (the refresh token changes) and try again.
    private suspend fun revoke(session: Session) {
        val api = bearerFactory.create(session.serverUrl, AuthApi::class.java)
        if (api.logout(LogoutRequest(session.refreshToken)).code() != HTTP_UNAUTHORIZED) return
        val renewed = refresher.refreshAfterFailure(session.accessToken, session.account) ?: return
        api.logout(LogoutRequest(renewed.refreshToken))
    }

    private companion object {
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_TOO_MANY_REQUESTS = 429
    }
}
