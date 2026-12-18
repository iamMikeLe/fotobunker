package app.fotobunker.viewer

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.ApiModule
import app.fotobunker.api.generated.model.Role
import app.fotobunker.library.LibraryRequestException
import app.fotobunker.session.InMemorySessionStore
import app.fotobunker.session.Session
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.UUID

class ViewerRepositoryTest {
    private val server = MockWebServer()
    private lateinit var repository: ViewerRepository
    private val id = "11111111-1111-4111-8111-111111111111"

    @Before
    fun start() {
        server.start()
        val session = Session(server.url("/").toString(), "access", "refresh", UUID.randomUUID(), Role.USER)
        repository = ViewerRepository(ApiClientFactory(OkHttpClient(), ApiModule.provideJson()), InMemorySessionStore(session))
    }

    @After
    fun stop() {
        server.shutdown()
    }

    @Test
    fun `deleting sends DELETE for the item and succeeds on 204`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(204))
            repository.delete(id)
            val request = server.takeRequest()
            assertEquals("DELETE", request.method)
            assertEquals("/api/v1/media/$id", request.path)
        }

    @Test
    fun `an item the server no longer has counts as deleted`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":{"code":"not_found","message":"gone"}}"""))
            repository.delete(id)
        }

    @Test
    fun `a server error is a failure`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(500))
            val failure = runCatching { repository.delete(id) }.exceptionOrNull()
            assertEquals(500, (failure as LibraryRequestException).statusCode)
        }

    @Test
    fun `the server address has no trailing slash`() =
        runTest {
            assertEquals(server.url("/").toString().trimEnd('/'), repository.serverAddress())
        }

    @Test
    fun `signed out is a failure`() =
        runTest {
            val signedOut = ViewerRepository(ApiClientFactory(OkHttpClient(), ApiModule.provideJson()), InMemorySessionStore())
            assertTrue(runCatching { signedOut.serverAddress() }.exceptionOrNull() is IOException)
        }
}
