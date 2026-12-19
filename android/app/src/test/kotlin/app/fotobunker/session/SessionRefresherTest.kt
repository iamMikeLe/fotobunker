package app.fotobunker.session

import app.fotobunker.api.ApiModule
import app.fotobunker.api.generated.model.Role
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.util.UUID

class SessionRefresherTest {
    private val server = MockWebServer()
    private val userId = UUID.randomUUID()
    private val address get() = "http://localhost:${server.port}"

    /** A store that cannot save the new tokens, the way an unavailable keystore cannot. */
    private class FailingSaveStore(
        private val inner: SessionStore,
        private val failure: () -> Exception,
    ) : SessionStore by inner {
        override suspend fun replaceIfCurrent(
            expected: Session,
            new: Session?,
        ): Boolean {
            if (new != null) throw failure()
            return inner.replaceIfCurrent(expected, new)
        }
    }

    @Before
    fun startServer() {
        server.start()
    }

    @After
    fun stopServer() {
        server.shutdown()
    }

    private fun refreshAfterFailedSave(failure: () -> Exception): Pair<Session?, Session?> {
        server.enqueue(
            MockResponse().setBody(
                """{"accessToken":"access-new","refreshToken":"refresh-new","expiresInSeconds":900,"userId":"$userId","role":"user"}""",
            ),
        )
        val old = Session(address, "access-old", "refresh-old", userId, Role.USER)
        val inner = InMemorySessionStore(old)
        val refresher = SessionRefresher(FailingSaveStore(inner, failure), OkHttpClient(), ApiModule.provideJson())

        val result = refresher.refreshAfterFailure("access-old", old.account)

        return result to runBlocking { inner.current() }
    }

    @Test
    fun `new tokens that cannot be saved clear the session, whatever the storage error`() {
        listOf<() -> Exception>(
            { IOException("disk full") },
            { GeneralSecurityException("keystore") },
            { ProviderException("keystore unavailable") },
        ).forEach { failure ->
            val (result, stored) = refreshAfterFailedSave(failure)

            assertNull(result)
            assertNull(stored)
        }
    }

    @Test
    fun `a refresh that is saved renews the session`() {
        server.enqueue(
            MockResponse().setBody(
                """{"accessToken":"access-new","refreshToken":"refresh-new","expiresInSeconds":900,"userId":"$userId","role":"user"}""",
            ),
        )
        val old = Session(address, "access-old", "refresh-old", userId, Role.USER)
        val store = InMemorySessionStore(old)

        val result = SessionRefresher(store, OkHttpClient(), ApiModule.provideJson()).refreshAfterFailure("access-old", old.account)

        assertEquals("access-new", result?.accessToken)
        assertEquals(result, runBlocking { store.current() })
    }
}
