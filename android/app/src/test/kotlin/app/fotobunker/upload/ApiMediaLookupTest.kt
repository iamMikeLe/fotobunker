package app.fotobunker.upload

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.ApiModule
import app.fotobunker.api.generated.model.Role
import app.fotobunker.session.InMemorySessionStore
import app.fotobunker.session.Session
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.util.UUID

class ApiMediaLookupTest {
    private val server = MockWebServer()
    private lateinit var lookup: ApiMediaLookup
    private val sha = "ab".repeat(32)

    @Before
    fun start() {
        server.start()
        val session = Session(server.url("/").toString(), "access", "refresh", UUID.randomUUID(), Role.USER)
        lookup = ApiMediaLookup(ApiClientFactory(OkHttpClient(), ApiModule.provideJson()), InMemorySessionStore(session))
    }

    @After
    fun stop() = server.shutdown()

    private fun unusable(response: MockResponse) {
        server.enqueue(response)
        assertThrows(UploadUnavailable::class.java) { kotlinx.coroutines.runBlocking { lookup.existingMediaId(sha) } }
    }

    @Test
    fun `a readable answer says whether the server has the file`() =
        runTest {
            server.enqueue(
                MockResponse()
                    .setBody(
                        """{"mediaId":"11111111-1111-4111-8111-111111111111"}""",
                    ).addHeader("Content-Type", "application/json"),
            )
            server.enqueue(MockResponse().setBody("""{"mediaId":null}""").addHeader("Content-Type", "application/json"))

            assertEquals("11111111-1111-4111-8111-111111111111", lookup.existingMediaId(sha))
            assertNull(lookup.existingMediaId(sha))
        }

    @Test
    fun `every other answer says the server cannot be used, and none of them refuses a file`() {
        for (status in listOf(400, 401, 403, 404, 408, 413, 429, 500, 502, 503, 504)) {
            unusable(MockResponse().setResponseCode(status).setBody("""{"code":"x","message":"y"}"""))
        }
        unusable(MockResponse().setResponseCode(302)) // a redirect without a place to go
        unusable(MockResponse().setBody("<html>proxy</html>").addHeader("Content-Type", "text/html"))
        unusable(MockResponse().setBody("not json").addHeader("Content-Type", "application/json"))
    }
}
