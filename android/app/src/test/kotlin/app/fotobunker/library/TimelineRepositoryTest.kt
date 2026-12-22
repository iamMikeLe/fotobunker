package app.fotobunker.library

import androidx.paging.PagingSource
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

class TimelineRepositoryTest {
    private val server = MockWebServer()
    private lateinit var repository: TimelineRepository

    @Before
    fun start() {
        server.start()
        val session = Session(server.url("/").toString(), "access", "refresh", UUID.randomUUID(), Role.USER)
        repository = TimelineRepository(ApiClientFactory(OkHttpClient(), ApiModule.provideJson()), InMemorySessionStore(session))
    }

    @After
    fun stop() {
        server.shutdown()
    }

    private fun itemJson(
        id: String,
        kind: String = "photo",
        takenAt: String = "2025-03-31T11:30:00Z",
        timezone: String = "\"Pacific/Auckland\"",
        durationMs: String = "null",
    ) = """{"id":"$id","kind":"$kind","sha256":"${"a".repeat(64)}","bytes":10,"originalBytes":20,"width":4,"height":3,
        "durationMs":$durationMs,"takenAt":"$takenAt","timezone":$timezone,"mime":"image/jpeg","hdr":false,"preset":null,
        "gps":null,"createdAt":"2025-04-01T00:00:00Z","deletedAt":null}"""

    private fun page(
        items: List<String>,
        next: String?,
    ) = MockResponse().setBody("""{"items":[${items.joinToString(",")}],"nextCursor":${next?.let { "\"$it\"" } ?: "null"}}""")

    private val first = "11111111-1111-4111-8111-111111111111"
    private val second = "22222222-2222-4222-8222-222222222222"
    private val video = "33333333-3333-4333-8333-333333333333"

    @Test
    fun `pages through two pages with the cursor from the first`() =
        runTest {
            server.enqueue(page(listOf(itemJson(first)), "cursor-1"))
            server.enqueue(page(listOf(itemJson(second), itemJson(video, "video", durationMs = "75000")), null))
            val source = TimelinePagingSource(repository)

            val one = source.load(PagingSource.LoadParams.Refresh(null, 2, false)) as PagingSource.LoadResult.Page
            val two = source.load(PagingSource.LoadParams.Append(checkNotNull(one.nextKey), 2, false)) as PagingSource.LoadResult.Page

            assertEquals(listOf(first), one.data.map { it.id })
            assertEquals("cursor-1", one.nextKey)
            assertEquals(listOf(second, video), two.data.map { it.id })
            assertNull(two.nextKey)
            assertEquals(true, two.data[1].isVideo)
            assertEquals(75_000L, two.data[1].durationMillis)
            assertEquals("Pacific/Auckland", one.data[0].timezone)
            val firstRequest = server.takeRequest()
            val secondRequest = server.takeRequest()
            assertEquals("/api/v1/media?limit=2", firstRequest.path)
            assertEquals("/api/v1/media?before=cursor-1&limit=2", secondRequest.path)
        }

    @Test
    fun `a failed page is an error that a retry can recover from`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(500).setBody("""{"code":"internal","message":"boom"}"""))
            server.enqueue(page(listOf(itemJson(first)), null))
            val source = TimelinePagingSource(repository)
            val params = PagingSource.LoadParams.Refresh<String>(null, 2, false)

            assertTrue(source.load(params) is PagingSource.LoadResult.Error)
            val retried = source.load(params) as PagingSource.LoadResult.Page

            assertEquals(listOf(first), retried.data.map { it.id })
        }

    @Test
    fun `reads used, saved and quota from the storage route`() =
        runTest {
            server.enqueue(MockResponse().setBody("""{"usedBytes":900,"savedBytes":300,"quotaBytes":null}"""))

            val storage = repository.storage()

            assertEquals(StorageSummary(usedBytes = 900, savedBytes = 300, quotaBytes = null), storage)
            assertEquals("/api/v1/me/storage", server.takeRequest().path)
        }

    @Test
    fun `a storage reply that is not Fotobunker JSON is an IOException`() =
        runTest {
            listOf("<html>sign in to the network</html>", """{"hello":"world"}""", "").forEach { body ->
                server.enqueue(MockResponse().setBody(body))

                val failure = runCatching { repository.storage() }.exceptionOrNull()

                assertTrue("$body gave $failure", failure is java.io.IOException)
            }
        }

    private fun uuids(count: Int) = (1..count).map { UUID(0L, it.toLong()).toString() }

    private fun idsIn(body: String) =
        Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
            .findAll(body)
            .map {
                it.value
            }.toList()

    @Test
    fun `moves a long selection to the trash in parts of 500`() =
        runTest {
            repeat(3) { server.enqueue(MockResponse().setResponseCode(204)) }
            val ids = uuids(1_200)

            val outcome = repository.moveToTrash(ids)

            assertEquals(TrashOutcome(moved = ids, notMoved = emptyList()), outcome)
            val requests = (1..3).map { server.takeRequest() }
            assertEquals(listOf("POST /api/v1/media/trash"), requests.map { "${it.method} ${it.path}" }.distinct())
            val sent = requests.map { idsIn(it.body.readUtf8()) }
            assertEquals(listOf(500, 500, 200), sent.map { it.size })
            assertEquals(ids, sent.flatten())
        }

    @Test
    fun `stops at the first part that fails and reports what was not moved`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(204))
            server.enqueue(MockResponse().setResponseCode(500).setBody("""{"code":"internal","message":"boom"}"""))
            val ids = uuids(1_200)

            val outcome = repository.moveToTrash(ids)

            assertEquals(ids.take(500), outcome.moved)
            assertEquals(ids.drop(500), outcome.notMoved)
            assertEquals(2, server.requestCount)
        }
}
