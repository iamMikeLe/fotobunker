package app.fotobunker.session

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.ApiModule
import app.fotobunker.api.generated.model.Role
import app.fotobunker.signin.ServerAddressError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.UUID

class SessionRepositoryTest {
    private val server = MockWebServer()
    private val store = InMemorySessionStore()
    private val plainClient = OkHttpClient()
    private val json = ApiModule.provideJson()
    private val userId = UUID.randomUUID()
    private val address get() = "http://localhost:${server.port}"

    private val lastAccount = InMemoryLastAccountStore()
    private val accountData = FakeAccountData(store, lastAccount)

    private fun repository() =
        ServerSessionRepository(
            store = store,
            plainFactory = ApiClientFactory(plainClient, json),
            bearerFactory = ApiClientFactory(plainClient.newBuilder().addInterceptor(BearerInterceptor(store)).build(), json),
            refresher = SessionRefresher(store, plainClient, json),
            allowLocalHttp = true,
            deviceName = "Test phone",
            lastAccount = lastAccount,
            accountData = accountData,
        )

    private fun tokenBody() =
        """{"accessToken":"access-1","refreshToken":"refresh-1","expiresInSeconds":900,"userId":"$userId","role":"admin"}"""

    @Before
    fun startServer() {
        server.start()
    }

    @After
    fun stopServer() {
        server.shutdown()
    }

    @Test
    fun `sign in stores the tokens and the server address`() =
        runTest {
            server.enqueue(MockResponse().setBody(tokenBody()))

            val result = repository().signIn("$address/", "mike", "secret")

            assertEquals(SignInResult.Success, result)
            assertEquals(Session(address, "access-1", "refresh-1", userId, Role.ADMIN), store.current())
            val request = server.takeRequest()
            assertEquals("/api/v1/auth/login", request.path)
            assertEquals(true, request.body.readUtf8().contains("\"deviceName\":\"Test phone\""))
        }

    @Test
    fun `a 401 is the wrong password error and stores nothing`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":"invalid_credentials","message":"No"}"""))

            val result = repository().signIn(address, "mike", "wrong")

            assertEquals(SignInResult.WrongCredentials, result)
            assertNull(store.current())
        }

    @Test
    fun `a 429 reports how long to wait`() =
        runTest {
            server.enqueue(
                MockResponse().setResponseCode(429).setHeader("Retry-After", "30").setBody("""{"code":"rate_limited","message":"Slow"}"""),
            )

            assertEquals(SignInResult.RateLimited(30), repository().signIn(address, "mike", "secret"))
        }

    @Test
    fun `an unreachable server is reported`() =
        runTest {
            server.shutdown()

            assertEquals(SignInResult.Unreachable, repository().signIn(address, "mike", "secret"))
        }

    @Test
    fun `plain http to another host is refused without any request`() =
        runTest {
            val result = repository().signIn("http://example.com", "mike", "secret")

            assertEquals(SignInResult.InvalidAddress(ServerAddressError.INSECURE_HTTP), result)
            assertEquals(0, server.requestCount)
        }

    @Test
    fun `a reply that is not from a Fotobunker server is a server error`() =
        runTest {
            server.enqueue(MockResponse().setBody("<html>hello</html>"))

            assertEquals(SignInResult.ServerError, repository().signIn(address, "mike", "secret"))
        }

    @Test
    fun `sign out revokes the session on the server and clears it`() =
        runTest {
            store.save(Session(address, "access-1", "refresh-1", userId, Role.USER))
            server.enqueue(MockResponse().setResponseCode(204))

            repository().signOut()

            assertNull(store.current())
            val request = server.takeRequest()
            assertEquals("/api/v1/auth/logout", request.path)
            assertEquals("Bearer access-1", request.getHeader("Authorization"))
        }

    @Test
    fun `sign out clears the session even when the server is unreachable`() =
        runTest {
            store.save(Session(address, "access-1", "refresh-1", userId, Role.USER))
            server.shutdown()

            repository().signOut()

            assertNull(store.current())
        }

    @Test
    fun `sign out with an expired access token renews it once and revokes the new refresh token`() =
        runTest {
            store.save(Session(address, "access-old", "refresh-old", userId, Role.USER))
            server.enqueue(MockResponse().setResponseCode(401))
            server.enqueue(MockResponse().setBody(tokenBody()))
            server.enqueue(MockResponse().setResponseCode(204))

            repository().signOut()

            assertNull(store.current())
            assertEquals("/api/v1/auth/logout", server.takeRequest().path)
            assertEquals("/api/v1/auth/refresh", server.takeRequest().path)
            val retry = server.takeRequest()
            assertEquals("/api/v1/auth/logout", retry.path)
            assertEquals("Bearer access-1", retry.getHeader("Authorization"))
            assertEquals(true, retry.body.readUtf8().contains("refresh-1"))
        }

    @Test
    fun `signing in again as the same account keeps the upload queue`() =
        runTest {
            lastAccount.account = Account(address, userId)
            server.enqueue(MockResponse().setBody(tokenBody()))

            val result = repository().signIn(address, "mike", "secret")

            assertEquals(SignInResult.Success, result)
            assertEquals(listOf("resume"), accountData.events)
            assertEquals(store.current(), accountData.sessionDuringResume)
        }

    @Test
    fun `a resume that fails does not fail the sign in`() =
        runTest {
            lastAccount.account = Account(address, userId)
            accountData.resumeFailures = 1
            server.enqueue(MockResponse().setBody(tokenBody()))

            val result = repository().signIn(address, "mike", "secret")

            assertEquals(SignInResult.Success, result)
            assertEquals(userId, store.current()?.userId)
        }

    @Test
    fun `a sign in during a slow sign out is kept`() =
        runTest {
            store.save(Session(address, "access-1", "refresh-1", userId, Role.ADMIN))
            server.enqueue(MockResponse().setResponseCode(204).setHeadersDelay(500, java.util.concurrent.TimeUnit.MILLISECONDS))
            val signingOut = async(Dispatchers.Default) { repository().signOut() }
            server.takeRequest() // the logout call is on its way
            val other = Session(address, "access-2", "refresh-2", UUID.randomUUID(), Role.USER)

            store.save(other)
            signingOut.await()

            assertEquals(other, store.current())
        }

    @Test
    fun `sign out ends the session whatever tokens it holds`() =
        runTest {
            store.save(Session(address, "access-1", "refresh-1", userId, Role.ADMIN))
            server.enqueue(MockResponse().setResponseCode(401))
            server.enqueue(MockResponse().setBody(tokenBody()))
            server.enqueue(MockResponse().setResponseCode(204))

            repository().signOut()

            assertNull(store.current())
        }

    @Test
    fun `signing in as another user clears the queue and backup before the session is saved`() =
        runTest {
            lastAccount.account = Account(address, UUID.randomUUID())
            server.enqueue(MockResponse().setBody(tokenBody()))

            val result = repository().signIn(address, "mike", "secret")

            assertEquals(SignInResult.Success, result)
            assertEquals(listOf("clear"), accountData.events)
            assertNull(accountData.sessionDuringClear)
            assertNull(accountData.lastAccountDuringClear)
            assertEquals(Account(address, userId), lastAccount.account)
        }

    @Test
    fun `signing in on another server clears the queue`() =
        runTest {
            lastAccount.account = Account("http://localhost:1", userId)
            server.enqueue(MockResponse().setBody(tokenBody()))

            repository().signIn(address, "mike", "secret")

            assertEquals(listOf("clear"), accountData.events)
        }

    @Test
    fun `the first sign in with no known account clears what the queue holds`() =
        runTest {
            server.enqueue(MockResponse().setBody(tokenBody()))

            repository().signIn(address, "mike", "secret")

            assertEquals(listOf("clear"), accountData.events)
        }

    @Test
    fun `a failed sign in leaves the queue and the remembered account alone`() =
        runTest {
            val previous = Account("http://localhost:1", userId)
            lastAccount.account = previous
            server.enqueue(MockResponse().setResponseCode(401).setBody("""{"code":"invalid_credentials","message":"No"}"""))

            repository().signIn(address, "mike", "wrong")

            assertEquals(emptyList<String>(), accountData.events)
            assertEquals(previous, lastAccount.account)
        }

    @Test
    fun `sign out stops the upload and backup work and keeps the remembered account`() =
        runTest {
            lastAccount.account = Account(address, userId)
            store.save(Session(address, "access-1", "refresh-1", userId, Role.ADMIN))
            server.enqueue(MockResponse().setResponseCode(204))

            repository().signOut()

            assertEquals(listOf("stop"), accountData.events)
            assertNull(store.current())
            assertEquals(Account(address, userId), lastAccount.account)
        }
}
