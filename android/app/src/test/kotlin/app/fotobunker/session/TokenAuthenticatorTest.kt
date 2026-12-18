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
                .authenticator(TokenAuthenticator(store, SessionRefresher(store, plain, ApiModule.provideJson())))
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
    fun `a rejected refresh signs out`() {
        serveRefreshableApi { MockResponse().setResponseCode(401).setBody("""{"code":"invalid_token","message":"No"}""") }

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
                        MockResponse().setResponseCode(401)
                    }
            }

        val response = get()

        assertEquals(401, response.code)
        assertEquals(1, refreshCount.get())
        assertNull(runBlocking { store.current() })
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

    private companion object {
        const val CALLS = 8
    }
}
