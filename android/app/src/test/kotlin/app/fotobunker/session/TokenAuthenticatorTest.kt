package app.fotobunker.session

import app.fotobunker.api.ApiModule
import app.fotobunker.api.generated.model.Role
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class TokenAuthenticatorTest {
    private val server = MockWebServer()
    private val userId = UUID.randomUUID()
    private val refreshCount = AtomicInteger()
    private val address get() = "http://localhost:${server.port}"
    private lateinit var store: InMemorySessionStore
    private lateinit var client: OkHttpClient

    @Before
    fun setUp() {
        server.start()
        store = InMemorySessionStore(Session(address, "access-old", "refresh-old", userId, Role.USER))
        val plain = OkHttpClient()
        client =
            plain
                .newBuilder()
                .addInterceptor(BearerInterceptor(store))
                .authenticator(TokenAuthenticator(SessionRefresher(store, plain, ApiModule.provideJson())))
                .build()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun refreshBody() =
        """{"accessToken":"access-new","refreshToken":"refresh-new","expiresInSeconds":900,"userId":"$userId","role":"user"}"""

    /** The API accepts only the new access token; refreshing takes a moment so concurrent calls overlap. */
    private fun serveRefreshableApi(refreshResponse: () -> MockResponse = { MockResponse().setBody(refreshBody()) }) {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    when (request.path) {
                        "/api/v1/auth/refresh" -> {
                            refreshCount.incrementAndGet()
                            Thread.sleep(150)
                            refreshResponse()
                        }
                        else ->
                            if (request.getHeader("Authorization") == "Bearer access-new") {
                                MockResponse().setBody("ok")
                            } else {
                                MockResponse().setResponseCode(401)
                            }
                    }
            }
    }

    private fun get() = client.newCall(Request.Builder().url("$address/api/v1/media").build()).execute()

    @Test
    fun `a 401 triggers one refresh and one retry with the new token`() {
        serveRefreshableApi()

        val response = get()

        assertEquals(200, response.code)
        assertEquals(1, refreshCount.get())
        assertEquals("access-new", runBlocking { store.current() }?.accessToken)
        assertEquals("refresh-new", runBlocking { store.current() }?.refreshToken)
    }

    @Test
    fun `concurrent 401s share a single refresh`() {
        serveRefreshableApi()
        val pool = Executors.newFixedThreadPool(6)

        val codes = (1..6).map { pool.submit<Int> { get().use { it.code } } }.map { it.get(10, TimeUnit.SECONDS) }
        pool.shutdown()

        assertEquals(List(6) { 200 }, codes)
        assertEquals(1, refreshCount.get())
    }

    @Test
    fun `more concurrent queued calls than the dispatcher allows still finish with one refresh`() {
        serveRefreshableApi()
        val done = java.util.concurrent.CountDownLatch(CALLS)
        val codes = java.util.concurrent.CopyOnWriteArrayList<Int>()
        repeat(CALLS) {
            client.newCall(Request.Builder().url("$address/api/v1/media").build()).enqueue(
                object : okhttp3.Callback {
                    override fun onFailure(
                        call: okhttp3.Call,
                        e: java.io.IOException,
                    ) {
                        done.countDown()
                    }

                    override fun onResponse(
                        call: okhttp3.Call,
                        response: okhttp3.Response,
                    ) {
                        codes += response.use { it.code }
                        done.countDown()
                    }
                },
            )
        }

        assertEquals(true, done.await(10, TimeUnit.SECONDS))
        assertEquals(List(CALLS) { 200 }, codes.toList())
        assertEquals(1, refreshCount.get())
    }

    @Test
    fun `a refresh the server refuses signs out`() {
        serveRefreshableApi { MockResponse().setResponseCode(401).setBody(SERVER_REFUSAL) }

        val response = get()

        assertEquals(401, response.code)
        assertNull(runBlocking { store.current() })
    }

    @Test
    fun `a request that still gets 401 after one refresh signs out`() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.path == "/api/v1/auth/refresh") {
                        refreshCount.incrementAndGet()
                        MockResponse().setBody(refreshBody())
                    } else {
                        MockResponse().setResponseCode(401).setBody(SERVER_REFUSAL)
                    }
            }

        val response = get()

        assertEquals(401, response.code)
        assertEquals(1, refreshCount.get())
        assertNull(runBlocking { store.current() })
    }

    @Test
    fun `a request that still gets a 401 that is not the servers keeps the session`() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.path == "/api/v1/auth/refresh") {
                        MockResponse().setBody(refreshBody())
                    } else {
                        MockResponse().setResponseCode(401).setBody("<html>sign in to the network</html>")
                    }
            }

        val response = get()

        assertEquals(401, response.code)
        assertEquals("refresh-new", runBlocking { store.current() }?.refreshToken)
    }

    @Test
    fun `other answers to a refresh keep the session and fail only that call`() {
        val answers =
            mapOf(
                "a proxy 401" to MockResponse().setResponseCode(401).setBody("<html>sign in</html>"),
                "a proxy 401 with empty body" to MockResponse().setResponseCode(401),
                "a 401 with another JSON shape" to MockResponse().setResponseCode(401).setBody("""{"error":"denied"}"""),
                "a 401 with another code" to MockResponse().setResponseCode(401).setBody("""{"code":"denied","message":"No"}"""),
                "a 401 with the code but no message" to MockResponse().setResponseCode(401).setBody("""{"code":"unauthorized"}"""),
                "a 401 with a JSON array" to MockResponse().setResponseCode(401).setBody("[]"),
                "a proxy 403" to MockResponse().setResponseCode(403).setBody("<html>blocked</html>"),
                "a 403 with the error shape" to MockResponse().setResponseCode(403).setBody(SERVER_REFUSAL),
                "a 400" to MockResponse().setResponseCode(400).setBody("""{"code":"validation_failed","message":"Bad"}"""),
                "a 404" to MockResponse().setResponseCode(404),
                "a 500" to MockResponse().setResponseCode(500).setBody("""{"code":"internal_error","message":"Oops"}"""),
                "a 502" to MockResponse().setResponseCode(502).setBody("<html>bad gateway</html>"),
                "a redirect to a sign-in page" to MockResponse().setResponseCode(302).setHeader("Location", "$address/signin"),
                "a 200 that is not JSON" to MockResponse().setBody("<html>sign in</html>"),
                "a 200 with other JSON" to MockResponse().setBody("""{"hello":"world"}"""),
                "a 200 with nothing" to MockResponse().setBody(""),
            )
        answers.forEach { (name, answer) ->
            serveRefreshableApi { answer.clone() }

            val response = get()

            assertEquals(name, 401, response.code)
            assertEquals(name, "refresh-old", runBlocking { store.current() }?.refreshToken)
        }
    }

    @Test
    fun `a network failure during refresh keeps the session`() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.path == "/api/v1/auth/refresh") {
                        MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_AFTER_REQUEST)
                    } else {
                        MockResponse().setResponseCode(401)
                    }
            }

        val failure = runCatching { get() }.exceptionOrNull()

        assertEquals("unexpected: $failure", true, failure is java.io.IOException)
        assertEquals("refresh-old", runBlocking { store.current() }?.refreshToken)
    }

    @Test
    fun `a refresh answer that is not valid keeps the session and fails only that call`() {
        serveRefreshableApi { MockResponse().setBody("<html>proxy error</html>") }

        val response = get()

        assertEquals(401, response.code)
        assertEquals("refresh-old", runBlocking { store.current() }?.refreshToken)
    }

    /** Answers 401 to every API call, and runs [onApiCall] first, with the number of the call. */
    private fun serveUnauthorized(onApiCall: (Int) -> Unit) {
        val calls = AtomicInteger()
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (request.path == "/api/v1/auth/refresh") {
                        refreshCount.incrementAndGet()
                        return MockResponse().setBody(refreshBody())
                    }
                    seenTokens += request.getHeader("Authorization").orEmpty()
                    onApiCall(calls.incrementAndGet())
                    return MockResponse().setResponseCode(401)
                }
            }
    }

    private val seenTokens = java.util.concurrent.CopyOnWriteArrayList<String>()

    private fun switchTo(session: Session) = runBlocking { store.save(session) }

    @Test
    fun `a call retries with the tokens a parallel refresh already stored for the same account`() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (request.getHeader("Authorization") == "Bearer access-new") return MockResponse().setBody("ok")
                    switchTo(Session(address, "access-new", "refresh-new", userId, Role.USER))
                    return MockResponse().setResponseCode(401)
                }
            }

        val response = get()

        assertEquals(200, response.code)
        assertEquals(0, refreshCount.get())
    }

    @Test
    fun `a call is not retried and the new session is kept when another user signed in meanwhile`() {
        val other = Session(address, "access-other", "refresh-other", UUID.randomUUID(), Role.USER)
        serveUnauthorized { switchTo(other) }

        val response = get()

        assertEquals(401, response.code)
        assertEquals(0, refreshCount.get())
        assertEquals(listOf("Bearer access-old"), seenTokens.toList())
        assertEquals(other, runBlocking { store.current() })
    }

    @Test
    fun `a call is not retried and the new session is kept when another server was signed in meanwhile`() {
        val other = Session("http://localhost:${server.port + 1}", "access-other", "refresh-other", userId, Role.USER)
        serveUnauthorized { switchTo(other) }

        val response = get()

        assertEquals(401, response.code)
        assertEquals(0, refreshCount.get())
        assertEquals(listOf("Bearer access-old"), seenTokens.toList())
        assertEquals(other, runBlocking { store.current() })
    }

    @Test
    fun `a late second 401 does not sign out a session that has newer tokens`() {
        val newer = Session(address, "access-newest", "refresh-newest", userId, Role.USER)
        serveUnauthorized { call -> if (call == 2) switchTo(newer) }

        val response = get()

        assertEquals(401, response.code)
        assertEquals(newer, runBlocking { store.current() })
    }

    @Test
    fun `a session switched while the refresh is answered keeps the new account`() {
        val other = Session(address, "access-other", "refresh-other", UUID.randomUUID(), Role.USER)
        serveRefreshableApi {
            switchTo(other)
            MockResponse().setBody(refreshBody())
        }

        val response = get()

        assertEquals(401, response.code)
        assertEquals(other, runBlocking { store.current() })
    }

    @Test
    fun `a sign out while the refresh is answered stays signed out`() {
        serveRefreshableApi {
            runBlocking { store.clear() }
            MockResponse().setBody(refreshBody())
        }

        val response = get()

        assertEquals(401, response.code)
        assertNull(runBlocking { store.current() })
    }

    @Test
    fun `a second 401 does not sign out an account that replaced the one the call was made with`() {
        val other = Session(address, "access-other", "refresh-other", UUID.randomUUID(), Role.USER)
        serveUnauthorized { call -> if (call == 2) switchTo(other) }

        val response = get()

        assertEquals(401, response.code)
        assertEquals(other, runBlocking { store.current() })
    }

    private companion object {
        const val SERVER_REFUSAL = """{"code":"unauthorized","message":"Sign in again"}"""
        const val CALLS = 8
    }
}
