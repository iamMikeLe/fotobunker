package app.fotobunker.api

import app.fotobunker.api.generated.api.HealthApi
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class ApiClientTest {
    private val server = MockWebServer()
    private val factory = ApiClientFactory(OkHttpClient(), ApiModule.provideJson())

    @Before
    fun startServer() {
        server.start()
    }

    @After
    fun stopServer() {
        server.shutdown()
    }

    @Test
    fun `calls GET health on the sign-in base URL and parses the reply`() =
        runTest {
            server.enqueue(MockResponse().setBody("""{"status":"ok","extra":"ignored"}"""))

            val api = factory.create(server.url("/").toString(), HealthApi::class.java)
            val response = api.apiV1HealthGet()

            assertEquals(200, response.code())
            assertEquals("ok", response.body()?.status?.value)
            assertEquals("/api/v1/health", server.takeRequest().path)
        }

    @Test
    fun `a base URL without a trailing slash still reaches the same route`() =
        runTest {
            server.enqueue(MockResponse().setBody("""{"status":"ok"}"""))

            val api = factory.create(server.url("/").toString().trimEnd('/'), HealthApi::class.java)
            api.apiV1HealthGet()

            assertEquals("/api/v1/health", server.takeRequest().path)
        }

    @Test
    fun `a reply that does not match the contract fails to parse`() =
        runTest {
            server.enqueue(MockResponse().setBody("""{"status":"broken"}"""))

            val api = factory.create(server.url("/").toString(), HealthApi::class.java)

            assertThrows(SerializationException::class.java) {
                kotlinx.coroutines.runBlocking { api.apiV1HealthGet() }
            }
        }
}
