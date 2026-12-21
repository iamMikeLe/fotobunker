package app.fotobunker.albums

import androidx.lifecycle.SavedStateHandle
import androidx.paging.testing.asSnapshot
import app.fotobunker.library.LibraryRefresh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AlbumItemsTest {
    private val server = MockWebServer()

    private fun item(id: String) =
        """{"id":"$id","kind":"photo","sha256":"${"a".repeat(64)}","bytes":10,"originalBytes":20,"width":4,"height":3,
        "durationMs":null,"takenAt":"2025-03-31T11:30:00Z","timezone":null,"mime":"image/jpeg","hdr":false,"preset":null,
        "gps":null,"createdAt":"2025-04-01T00:00:00Z","deletedAt":null}"""

    @Before
    fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) =
                    if (request.path.orEmpty().endsWith("/media") || request.path.orEmpty().contains("/media?")) {
                        MockResponse().setBody("""{"items":[${item(MEDIA_A)},${item(MEDIA_B)}],"nextCursor":null}""")
                    } else {
                        albumResponse(count = 2)
                    }
            }
        server.start()
    }

    @After
    fun stop() {
        server.shutdown()
        Dispatchers.resetMain()
    }

    @Test
    fun `a deleted item leaves the album items and the list can be read again`() =
        runTest {
            val viewModel =
                AlbumDetailViewModel(
                    SavedStateHandle(mapOf("albumId" to ALBUM_ID)),
                    repositoryFor(server),
                    LibraryRefresh(),
                    timelineRepositoryFor(server),
                ) { error("no images") }
            assertEquals(listOf(MEDIA_A, MEDIA_B), viewModel.items.asSnapshot().map { it.id })
            viewModel.itemDeleted(MEDIA_A)
            assertEquals(listOf(MEDIA_B), viewModel.items.asSnapshot().map { it.id })
        }
}
