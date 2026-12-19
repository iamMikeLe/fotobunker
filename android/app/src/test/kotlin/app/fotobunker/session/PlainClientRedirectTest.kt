package app.fotobunker.session

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.ApiModule
import app.fotobunker.api.generated.model.Role
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.UUID

/** The client that sends a password or a refresh token in a body answers a redirect as it is, and goes nowhere. */
class PlainClientRedirectTest {
    private val server = MockWebServer()
    private val elsewhere = MockWebServer()
    private val json = ApiModule.provideJson()
    private val userId = UUID.randomUUID()
    private val address get() = "http://localhost:${server.port}"
    private val codes = listOf(301, 302, 307, 308)

    @Before
    fun startServers() {
        server.start()
        elsewhere.start()
    }

    @After
    fun stopServers() {
        server.shutdown()
        elsewhere.shutdown()
    }

    // The other server is reached under another host name, so it is another origin.
    private fun destinations() = listOf("http://127.0.0.1:${elsewhere.port}/api/v1/auth/login", "$address/moved/api/v1/auth/login")

    private fun redirect(
        code: Int,
        to: String,
    ) = MockResponse().setResponseCode(code).setHeader("Location", to)

    private fun everyRedirect(check: (code: Int, to: String) -> Unit) =
        codes.forEach { code -> destinations().forEach { to -> check(code, to) } }

    @Test
    fun `signing in through a redirect fails with the unexpected answer and sends nothing on`() =
        everyRedirect { code, to ->
            val store = InMemorySessionStore()
            val lastAccount = InMemoryLastAccountStore()
            val plain = ApiModule.provideOkHttpClient()
            val repository =
                ServerSessionRepository(
                    store = store,
                    plainFactory = ApiClientFactory(plain, json),
                    bearerFactory = ApiClientFactory(plain, json),
                    refresher = SessionRefresher(store, plain, json),
                    allowLocalHttp = true,
                    deviceName = null,
                    lastAccount = lastAccount,
                    accountData = FakeAccountData(store, lastAccount),
                )
            val before = server.requestCount
            server.enqueue(redirect(code, to))

            val result = runBlocking { repository.signIn(address, "mike", "secret") }

            assertEquals("$code to $to", SignInResult.ServerError, result)
            assertNull(runBlocking { store.current() })
            assertEquals(before + 1, server.requestCount)
            assertEquals("$code to $to", 0, elsewhere.requestCount)
        }

    @Test
    fun `a redirect while renewing the session keeps it and sends nothing on`() =
        everyRedirect { code, to ->
            val old = Session(address, "access-old", "refresh-old", userId, Role.USER)
            val store = InMemorySessionStore(old)
            val refresher = SessionRefresher(store, ApiModule.provideOkHttpClient(), json)
            server.enqueue(redirect(code, to))

            val result = refresher.refreshAfterFailure("access-old", old.account)

            assertNull("$code to $to", result)
            assertEquals(old, runBlocking { store.current() })
            assertEquals("$code to $to", 0, elsewhere.requestCount)
        }

    @Test
    fun `signing out through a redirect still forgets the session and sends nothing on`() =
        everyRedirect { code, to ->
            val old = Session(address, "access-old", "refresh-old", userId, Role.USER)
            val store = InMemorySessionStore(old)
            val lastAccount = InMemoryLastAccountStore()
            val plain = ApiModule.provideOkHttpClient()
            val repository =
                ServerSessionRepository(
                    store = store,
                    plainFactory = ApiClientFactory(plain, json),
                    bearerFactory = ApiClientFactory(plain.newBuilder().addInterceptor(BearerInterceptor(store)).build(), json),
                    refresher = SessionRefresher(store, plain, json),
                    allowLocalHttp = true,
                    deviceName = null,
                    lastAccount = lastAccount,
                    accountData = FakeAccountData(store, lastAccount),
                )
            server.enqueue(redirect(code, to))

            runBlocking { repository.signOut() }

            assertNull("$code to $to", runBlocking { store.current() })
            assertEquals("$code to $to", 0, elsewhere.requestCount)
        }

    @Test
    fun `the signed-in client still follows a redirect on the same server`() {
        val store = InMemorySessionStore(Session(address, "access-1", "refresh-1", userId, Role.USER))
        val refresher = SessionRefresher(store, ApiModule.provideOkHttpClient(), json)
        val client = SessionModule.provideAuthenticatedClient(ApiModule.provideOkHttpClient(), store, refresher)
        server.enqueue(redirect(302, "$address/moved"))
        server.enqueue(MockResponse().setBody("ok"))

        val reply =
            client
                .newCall(
                    okhttp3.Request
                        .Builder()
                        .url("$address/api/v1/media")
                        .build(),
                ).execute()

        reply.use { assertEquals("ok", it.body.string()) }
        assertEquals(2, server.requestCount)
    }
}
