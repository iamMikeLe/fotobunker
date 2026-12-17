package app.fotobunker.session

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.generated.api.AuthApi
import app.fotobunker.api.generated.model.LoginRequest
import app.fotobunker.api.generated.model.LogoutRequest
import app.fotobunker.signin.ServerAddressError
import app.fotobunker.signin.ServerAddressResult
import app.fotobunker.signin.parseServerAddress
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.SerializationException
import java.io.IOException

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
    private val allowLocalHttp: Boolean,
    private val deviceName: String?,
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
                    store.save(Session(url, tokens.accessToken, tokens.refreshToken, tokens.userId, tokens.role))
                    SignInResult.Success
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

    /** Revokes the session on the server when it can, and always forgets it on this phone. */
    override suspend fun signOut() {
        val session = store.current() ?: return
        try {
            bearerFactory.create(session.serverUrl, AuthApi::class.java).logout(LogoutRequest(session.refreshToken))
        } catch (error: IOException) {
            // Offline: the server session expires on its own.
        } finally {
            store.clear()
        }
    }

    private companion object {
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_TOO_MANY_REQUESTS = 429
    }
}
