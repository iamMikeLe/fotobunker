package app.fotobunker.session

import app.fotobunker.api.generated.model.Role
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

class BearerInterceptorTest {
    private val session = Session("https://photos.example.com:8443", "access-token", "refresh-token", UUID.randomUUID(), Role.USER)

    /** The headers each call carried when it reached the network, which here is a stub that answers 200. */
    private fun tokenSentTo(
        url: String,
        stored: Session? = session,
        header: String? = null,
    ): String? {
        var sent: String? = null
        val client =
            OkHttpClient
                .Builder()
                .addInterceptor(BearerInterceptor(InMemorySessionStore(stored)))
                .addInterceptor { chain ->
                    sent = chain.request().header("Authorization")
                    Response
                        .Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .build()
                }.build()
        client
            .newCall(
                Request
                    .Builder()
                    .url(url)
                    .apply { header?.let { header("Authorization", it) } }
                    .build(),
            ).execute()
            .close()
        return sent
    }

    @Test
    fun `a call to the signed-in server carries the token`() {
        assertEquals("Bearer access-token", tokenSentTo("https://photos.example.com:8443/api/v1/media"))
    }

    @Test
    fun `a call to another host carries no token`() {
        assertNull(tokenSentTo("https://other.example.com:8443/api/v1/media"))
    }

    @Test
    fun `a call to another port on the same host carries no token`() {
        assertNull(tokenSentTo("https://photos.example.com:9443/api/v1/media"))
    }

    @Test
    fun `a call over another scheme carries no token`() {
        assertNull(tokenSentTo("http://photos.example.com:8443/api/v1/media"))
    }

    @Test
    fun `a call when signed out carries no token`() {
        assertNull(tokenSentTo("https://photos.example.com:8443/api/v1/media", stored = null))
    }

    @Test
    fun `a call that already has an authorization header keeps it`() {
        assertEquals("Bearer other", tokenSentTo("https://photos.example.com:8443/api/v1/media", header = "Bearer other"))
    }
}
