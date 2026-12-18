package app.fotobunker.session

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

/** Adds the access token to calls to the signed-in server, and to no other host. */
class BearerInterceptor(
    private val store: SessionStore,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val session = runBlocking { store.current() }
        val server = session?.serverUrl?.toHttpUrlOrNull()
        val sameServer = server != null && server.host == request.url.host && server.port == request.url.port
        if (session == null || !sameServer || request.header("Authorization") != null) return chain.proceed(request)
        return chain.proceed(request.newBuilder().header("Authorization", "Bearer ${session.accessToken}").build())
    }
}
