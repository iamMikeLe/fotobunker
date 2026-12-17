package app.fotobunker.api

import app.fotobunker.api.generated.api.AuthApi
import app.fotobunker.api.generated.api.HealthApi
import app.fotobunker.api.generated.model.Album
import app.fotobunker.api.generated.model.LoginRequest
import app.fotobunker.api.generated.model.Role
import app.fotobunker.api.generated.model.StorageUsage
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
            val response = api.getHealth()

            assertEquals(200, response.code())
            assertEquals("ok", response.body()?.status?.value)
            assertEquals("/api/v1/health", server.takeRequest().path)
        }

    @Test
    fun `a base URL without a trailing slash still reaches the same route`() =
        runTest {
            server.enqueue(MockResponse().setBody("""{"status":"ok"}"""))

            val api = factory.create(server.url("/").toString().trimEnd('/'), HealthApi::class.java)
            api.getHealth()

            assertEquals("/api/v1/health", server.takeRequest().path)
        }

    @Test
    fun `a reply that does not match the contract fails to parse`() =
        runTest {
            server.enqueue(MockResponse().setBody("""{"status":"broken"}"""))

            val api = factory.create(server.url("/").toString(), HealthApi::class.java)

            try {
                api.getHealth()
                fail("expected the reply to be rejected")
            } catch (expected: SerializationException) {
                // the reply does not match the contract
            }
        }

    @Test
    fun `parses a UUID in a login reply`() =
        runTest {
            server.enqueue(
                MockResponse().setBody(
                    """{"accessToken":"a","refreshToken":"r","expiresInSeconds":900,""" +
                        """"userId":"3f2b8c1e-9d4a-4e6f-8a1b-2c3d4e5f6a7b","role":"admin"}""",
                ),
            )

            val api = factory.create(server.url("/").toString(), AuthApi::class.java)
            val tokens = api.login(LoginRequest("ana", "secret")).body()

            assertEquals(UUID.fromString("3f2b8c1e-9d4a-4e6f-8a1b-2c3d4e5f6a7b"), tokens?.userId)
            assertEquals(Role.ADMIN, tokens?.role)
        }

    @Test
    fun `an album date-time is read in the server format and with an offset`() {
        assertEquals(OffsetDateTime.parse("2026-12-17T21:00:00Z"), album(createdAt = "2026-12-17T21:00:00.000Z").createdAt)
        assertEquals(OffsetDateTime.parse("2026-12-17T10:15:30+01:00"), album(createdAt = "2026-12-17T10:15:30+01:00").createdAt)
    }

    @Test
    fun `a malformed id or date-time is rejected as a serialization error`() {
        assertThrows(SerializationException::class.java) { album(id = "nope") }
        assertThrows(SerializationException::class.java) { album(createdAt = "yesterday") }
    }

    @Test
    fun `a byte count above 32 bits is read as a Long`() {
        val usage =
            ApiModule.provideJson().decodeFromString<StorageUsage>(
                """{"usedBytes":5000000000,"savedBytes":1,"quotaBytes":null}""",
            )

        assertEquals(5_000_000_000L, usage.usedBytes)
    }

    private fun album(
        id: String = "3f2b8c1e-9d4a-4e6f-8a1b-2c3d4e5f6a7b",
        createdAt: String = "2026-12-17T21:00:00.000Z",
    ): Album =
        ApiModule.provideJson().decodeFromString<Album>(
            """{"id":"$id","name":"Trip","coverMediaId":null,"mediaCount":2,"createdAt":"$createdAt"}""",
        )
}
