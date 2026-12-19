package app.fotobunker.library

import androidx.lifecycle.SavedStateHandle
import androidx.paging.testing.asSnapshot
import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.ApiModule
import app.fotobunker.api.generated.model.Role
import app.fotobunker.session.InMemorySessionStore
import app.fotobunker.session.Session
import coil3.ImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.OkHttpClient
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
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryItemsTest {
    private val server = MockWebServer()
    private val first = "11111111-1111-4111-8111-111111111111"
    private val second = "22222222-2222-4222-8222-222222222222"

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
                    if (request.path.orEmpty().contains("/me/storage")) {
                        MockResponse().setBody("""{"usedBytes":1,"savedBytes":0,"quotaBytes":null}""")
                    } else {
                        MockResponse().setBody("""{"items":[${item(first)},${item(second)}],"nextCursor":null}""")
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
    fun `an item moved to the trash leaves the items the grid and the viewer share`() =
        runTest {
            val session = Session(server.url("/").toString(), "access", "refresh", UUID.randomUUID(), Role.USER)
            val repository = TimelineRepository(ApiClientFactory(OkHttpClient(), ApiModule.provideJson()), InMemorySessionStore(session))
            val refresh = LibraryRefresh()
            val viewModel =
                LibraryViewModel(
                    repository,
                    refresh,
                    ImageLoader.Builder(RuntimeEnvironment.getApplication()).build(),
                    SavedStateHandle(),
                )
            assertEquals(listOf(first, second), viewModel.items.asSnapshot().map { it.id })
            viewModel.selection.toggle(first)
            viewModel.selection.toggle(second)
            // Deleted from an album: the library hides it and drops it from the selection, without a reload.
            refresh.itemDeleted(first)
            assertEquals(setOf(second), viewModel.selection.ids.value)
            assertEquals(0, refresh.version.value)
            assertEquals(listOf(second), viewModel.items.asSnapshot().map { it.id })
        }
}
