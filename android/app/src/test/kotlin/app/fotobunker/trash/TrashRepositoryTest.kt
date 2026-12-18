package app.fotobunker.trash

import androidx.paging.PagingSource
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
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.util.UUID

class TrashRepositoryTest {
    private val server = MockWebServer()
    private lateinit var repository: TrashRepository
    private val first = "11111111-1111-4111-8111-111111111111"
    private val second = "22222222-2222-4222-8222-222222222222"

    @Before
    fun start() {
        server.start()
        val session = Session(server.url("/").toString(), "access", "refresh", UUID.randomUUID(), Role.USER)
        repository = TrashRepository(ApiClientFactory(OkHttpClient(), ApiModule.provideJson()), InMemorySessionStore(session))
    }

    @After
    fun stop() {
        server.shutdown()
    }

    private fun itemJson(
        id: String,
        deletedAt: String = "2025-04-01T00:00:00Z",
    ) = """{"id":"$id","kind":"photo","sha256":"${"a".repeat(64)}","bytes":10,"originalBytes":20,"width":4,"height":3,
        "durationMs":null,"takenAt":"2025-03-31T11:30:00Z","timezone":null,"mime":"image/jpeg","hdr":false,"preset":null,
        "gps":null,"createdAt":"2025-04-01T00:00:00Z","deletedAt":"$deletedAt"}"""

    @Test
    fun `pages through the trash with the cursor from the first page`() =
        runTest {
            server.enqueue(MockResponse().setBody("""{"items":[${itemJson(first)}],"nextCursor":"cursor-1"}"""))
            server.enqueue(MockResponse().setBody("""{"items":[${itemJson(second, "2025-03-20T00:00:00Z")}],"nextCursor":null}"""))
            val source = TrashPagingSource(repository)

            val one = source.load(PagingSource.LoadParams.Refresh(null, 2, false)) as PagingSource.LoadResult.Page
            val two = source.load(PagingSource.LoadParams.Append(checkNotNull(one.nextKey), 2, false)) as PagingSource.LoadResult.Page

            assertEquals(listOf(first), one.data.map { it.item.id })
            assertEquals(Instant.parse("2025-04-01T00:00:00Z"), one.data[0].deletedAt)
            assertEquals(listOf(second), two.data.map { it.item.id })
            assertNull(two.nextKey)
            assertEquals("/api/v1/media/trash?limit=2", server.takeRequest().path)
            assertEquals("/api/v1/media/trash?before=cursor-1&limit=2", server.takeRequest().path)
        }

    @Test
    fun `restores an item with a post to its restore route`() =
        runTest {
            server.enqueue(MockResponse().setBody(itemJson(first).replace("\"2025-04-01T00:00:00Z\"}", "null}")))

            repository.restore(first)

            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/api/v1/media/$first/restore", request.path)
        }

    @Test
    fun `an item that is already gone is an error with its status`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(404).setBody("""{"code":"not_found","message":"gone"}"""))

            try {
                repository.restore(first)
                fail("expected an error")
            } catch (error: LibraryRequestException) {
                assertEquals(404, error.statusCode)
            }
        }

    @Test
    fun `counts the days left from the 30 day stay in the trash and never goes below zero`() {
        val deleted = Instant.parse("2025-04-01T00:00:00Z")

        assertEquals(30, daysLeftInTrash(deleted, deleted))
        assertEquals(30, daysLeftInTrash(deleted, deleted.plusSeconds(60)))
        assertEquals(1, daysLeftInTrash(deleted, Instant.parse("2025-04-30T12:00:00Z")))
        assertEquals(0, daysLeftInTrash(deleted, Instant.parse("2025-05-02T00:00:00Z")))
        assertTrue(daysLeftInTrash(deleted, Instant.parse("2026-01-01T00:00:00Z")) == 0)
    }
}
