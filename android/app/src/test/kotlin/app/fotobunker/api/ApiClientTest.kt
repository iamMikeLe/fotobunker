package app.fotobunker.api

import app.fotobunker.api.generated.api.AuthApi
import app.fotobunker.api.generated.api.HealthApi
import app.fotobunker.api.generated.model.Album
import app.fotobunker.api.generated.model.ApiV1AuthLoginPostRequest
import app.fotobunker.api.generated.model.TokenPair
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.time.OffsetDateTime
import java.util.UUID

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

            try {
                api.apiV1HealthGet()
                fail("expected the reply to be rejected")
            } catch (expected: SerializationException) {
                // the reply does not match the contract
            }
        }

    @Test
    fun `parses a UUID and a date-time in a reply`() =
        runTest {
            server.enqueue(
                MockResponse().setBody(
                    """{"accessToken":"a","refreshToken":"r","expiresInSeconds":900,""" +
                        """"userId":"3f2b8c1e-9d4a-4e6f-8a1b-2c3d4e5f6a7b","role":"admin"}""",
                ),
            )

            val api = factory.create(server.url("/").toString(), AuthApi::class.java)
            val tokens = api.apiV1AuthLoginPost(ApiV1AuthLoginPostRequest("ana", "secret")).body()

            assertEquals(UUID.fromString("3f2b8c1e-9d4a-4e6f-8a1b-2c3d4e5f6a7b"), tokens?.userId)
            assertEquals(TokenPair.Role.ADMIN, tokens?.role)
        }

    @Test
    fun `an album date-time is read with its offset and a malformed id is rejected`() {
        val json = ApiModule.provideJson()
        val album =
            json.decodeFromString<Album>(
                """{"id":"3f2b8c1e-9d4a-4e6f-8a1b-2c3d4e5f6a7b","name":"Trip","coverMediaId":null,""" +
                    """"mediaCount":2,"createdAt":"2026-12-17T10:15:30+01:00"}""",
            )

        assertEquals(OffsetDateTime.parse("2026-12-17T10:15:30+01:00"), album.createdAt)
        assertThrows(IllegalArgumentException::class.java) {
            json.decodeFromString<Album>(
                """{"id":"nope","name":"x","coverMediaId":null,"mediaCount":0,"createdAt":"2026-12-17T10:15:30Z"}""",
            )
        }
    }
}
