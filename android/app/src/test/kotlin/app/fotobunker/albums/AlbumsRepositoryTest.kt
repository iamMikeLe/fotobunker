package app.fotobunker.albums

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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.UUID

class AlbumsRepositoryTest {
    private val server = MockWebServer()
    private lateinit var repository: AlbumsRepository

    private val albumId = "44444444-4444-4444-8444-444444444444"
    private val coverId = "55555555-5555-4555-8555-555555555555"

    @Before
    fun start() {
        server.start()
        val session = Session(server.url("/").toString(), "access", "refresh", UUID.randomUUID(), Role.USER)
        repository = AlbumsRepository(ApiClientFactory(OkHttpClient(), ApiModule.provideJson()), InMemorySessionStore(session))
    }

    @After
    fun stop() {
        server.shutdown()
    }

    private fun albumJson(
        name: String,
        cover: String? = null,
        count: Int = 0,
    ) = """{"id":"$albumId","name":"$name","coverMediaId":${cover?.let { "\"$it\"" } ?: "null"},"mediaCount":$count,
        "createdAt":"2025-04-01T00:00:00Z"}"""

    private fun mediaJson(id: String) =
        """{"id":"$id","kind":"photo","sha256":"${"a".repeat(64)}","bytes":10,"originalBytes":20,"width":4,"height":3,
        "durationMs":null,"takenAt":"2025-03-31T11:30:00Z","timezone":null,"mime":"image/jpeg","hdr":false,"preset":null,
        "gps":null,"createdAt":"2025-04-01T00:00:00Z","deletedAt":null}"""

    @Test
    fun `creates an album with the name and reads it back in the list`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(201).setBody(albumJson("Summer")))
            server.enqueue(MockResponse().setBody("""{"albums":[${albumJson("Summer", coverId, 3)}]}"""))

            val created = repository.create("Summer")
            val albums = repository.list()

            assertEquals(AlbumSummary(albumId, "Summer", null, 0), created)
            assertEquals(listOf(AlbumSummary(albumId, "Summer", coverId, 3)), albums)
            val createRequest = server.takeRequest()
            assertEquals("POST", createRequest.method)
            assertEquals("/api/v1/albums", createRequest.path)
            assertEquals("""{"name":"Summer"}""", createRequest.body.readUtf8())
            assertEquals("/api/v1/albums", server.takeRequest().path)
        }

    @Test
    fun `adds more than 500 items in batches of at most 500`() =
        runTest {
            repeat(3) { server.enqueue(MockResponse().setResponseCode(204)) }
            val ids = (1..1_200).map { UUID(0, it.toLong()).toString() }

            repository.addMedia(albumId, ids)

            val sizes = (1..3).map { Regex("\"[0-9a-f-]{36}\"").findAll(server.takeRequest().body.readUtf8()).count() }
            assertEquals(listOf(500, 500, 200), sizes)
            assertEquals(3, server.requestCount)
        }

    @Test
    fun `a 404 on add is raised with its status and stops the remaining batches`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(404).setBody("""{"code":"not_found","message":"no"}"""))
            val ids = (1..600).map { UUID(0, it.toLong()).toString() }

            val failure = runCatching { repository.addMedia(albumId, ids) }.exceptionOrNull()

            assertEquals(404, (failure as? LibraryRequestException)?.statusCode)
            assertEquals(1, server.requestCount)
        }

    @Test
    fun `pages an album with the cursor`() =
        runTest {
            val first = "11111111-1111-4111-8111-111111111111"
            server.enqueue(MockResponse().setBody("""{"items":[${mediaJson(first)}],"nextCursor":"c1"}"""))
            server.enqueue(MockResponse().setBody("""{"items":[],"nextCursor":null}"""))

            val one = repository.page(albumId, null, 2)
            val two = repository.page(albumId, one.nextCursor, 2)

            assertEquals(listOf(first), one.items.map { it.id })
            assertEquals("c1", one.nextCursor)
            assertNull(two.nextCursor)
            assertEquals("/api/v1/albums/$albumId/media?limit=2", server.takeRequest().path)
            assertEquals("/api/v1/albums/$albumId/media?before=c1&limit=2", server.takeRequest().path)
        }

    @Test
    fun `renames, sets the cover, removes an item and deletes`() =
        runTest {
            server.enqueue(MockResponse().setBody(albumJson("Autumn")))
            server.enqueue(MockResponse().setBody(albumJson("Autumn", coverId, 1)))
            server.enqueue(MockResponse().setResponseCode(204))
            server.enqueue(MockResponse().setResponseCode(204))

            assertEquals("Autumn", repository.rename(albumId, "Autumn").name)
            assertEquals(coverId, repository.setCover(albumId, coverId).coverMediaId)
            repository.removeManyMedia(albumId, listOf(coverId))
            repository.delete(albumId)

            assertEquals(
                """{"name":"Autumn"}""",
                server
                    .takeRequest()
                    .also { assertEquals("PATCH", it.method) }
                    .body
                    .readUtf8(),
            )
            assertEquals("""{"coverMediaId":"$coverId"}""", server.takeRequest().body.readUtf8())
            val removal = server.takeRequest()
            assertEquals("POST", removal.method)
            assertEquals("/api/v1/albums/$albumId/media/remove", removal.path)
            assertEquals("""{"mediaIds":["$coverId"]}""", removal.body.readUtf8())
            assertEquals("/api/v1/albums/$albumId", server.takeRequest().also { assertEquals("DELETE", it.method) }.path)
        }

    @Test
    fun `a failed list raises the status`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(500).setBody("""{"code":"internal","message":"boom"}"""))

            val failure = runCatching { repository.list() }.exceptionOrNull()

            assertEquals(500, (failure as? LibraryRequestException)?.statusCode)
        }
}
