package app.fotobunker.library

import androidx.lifecycle.SavedStateHandle
import androidx.paging.PagingData
import androidx.paging.testing.asSnapshot
import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.ApiModule
import app.fotobunker.api.generated.model.Role
import app.fotobunker.session.InMemorySessionStore
import app.fotobunker.session.Session
import coil3.ImageLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryTrashSelectionTest {
    private val server = MockWebServer()
    private val first = "11111111-1111-4111-8111-111111111111"
    private val second = "22222222-2222-4222-8222-222222222222"
    private val third = "33333333-3333-4333-8333-333333333333"
    private lateinit var mainThread: ExecutorService
    private var gridJob: Job? = null
    private val trashRequests = CopyOnWriteArrayList<String>()

    @Volatile private var trashReply = MockResponse().setResponseCode(204)

    private fun item(id: String) =
        """{"id":"$id","kind":"photo","sha256":"${"a".repeat(64)}","bytes":10,"originalBytes":20,"width":4,"height":3,
        "durationMs":null,"takenAt":"2025-03-31T11:30:00Z","timezone":null,"mime":"image/jpeg","hdr":false,"preset":null,
        "gps":null,"createdAt":"2025-04-01T00:00:00Z","deletedAt":null}"""

    @Before
    fun start() {
        // One thread for Main, so the view model always resumes there and never races the test thread.
        mainThread = Executors.newSingleThreadExecutor()
        Dispatchers.setMain(mainThread.asCoroutineDispatcher())
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.path.orEmpty()
                    return when {
                        path.contains("/me/storage") -> MockResponse().setBody("""{"usedBytes":1,"savedBytes":0,"quotaBytes":null}""")
                        request.method == "POST" && path.endsWith("/media/trash") -> {
                            trashRequests += request.body.readUtf8()
                            trashReply
                        }
                        else -> MockResponse().setBody("""{"items":[${item(first)},${item(second)},${item(third)}],"nextCursor":null}""")
                    }
                }
            }
        server.start()
    }

    @After
    fun stop() {
        gridJob?.cancel()
        server.shutdown()
        Dispatchers.resetMain()
        mainThread.shutdown()
    }

    private fun viewModel(): LibraryViewModel {
        val session = Session(server.url("/").toString(), "access", "refresh", UUID.randomUUID(), Role.USER)
        val repository = TimelineRepository(ApiClientFactory(OkHttpClient(), ApiModule.provideJson()), InMemorySessionStore(session))
        return LibraryViewModel(
            repository,
            LibraryRefresh(),
            ImageLoader.Builder(RuntimeEnvironment.getApplication()).build(),
            SavedStateHandle(),
        )
    }

    private fun StateFlow<LibraryUiState>.await(predicate: (LibraryUiState) -> Boolean) =
        runBlocking {
            withTimeout(5_000) { first(predicate) }
        }

    // Every PagingData the grid is given, in order. The view model emits exactly one at the start and one per trash,
    // so a test waits for the next one instead of reading the grid while the filtered data is still on its way.
    private fun collectGrid(viewModel: LibraryViewModel): Channel<PagingData<TimelineItem>> {
        val emissions = Channel<PagingData<TimelineItem>>(Channel.UNLIMITED)
        gridJob = CoroutineScope(Dispatchers.Main).launch { viewModel.items.collect { emissions.send(it) } }
        return emissions
    }

    private suspend fun Channel<PagingData<TimelineItem>>.nextIds(): List<String> {
        // Real time: the test scheduler would skip a virtual timeout the moment it is idle.
        val data = withContext(Dispatchers.Default.limitedParallelism(1)) { withTimeout(5_000) { receive() } }
        return withContext(Dispatchers.Main) { flowOf(data).asSnapshot().map { it.id } }
    }

    @Test
    fun `trashing the selection hides the items and clears the selection`() =
        runTest {
            val viewModel = viewModel()
            val grid = collectGrid(viewModel)
            assertEquals(listOf(first, second, third), grid.nextIds())
            viewModel.selection.toggle(first)
            viewModel.selection.toggle(second)

            viewModel.trashSelection()
            viewModel.state.await { !it.trashing }

            assertEquals(listOf(third), grid.nextIds())
            assertEquals(emptySet<String>(), viewModel.selection.ids.value)
            assertEquals(0, viewModel.state.value.trashNotMoved)
            assertEquals(1, trashRequests.size)
        }

    @Test
    fun `a failed trash keeps every photo selected and says how many were not moved`() =
        runTest {
            trashReply = MockResponse().setResponseCode(500).setBody("""{"code":"internal","message":"boom"}""")
            val viewModel = viewModel()
            val grid = collectGrid(viewModel)
            assertEquals(3, grid.nextIds().size)
            viewModel.selection.toggle(first)
            viewModel.selection.toggle(second)

            viewModel.trashSelection()
            val state = viewModel.state.await { !it.trashing && it.trashNotMoved > 0 }

            assertEquals(2, state.trashNotMoved)
            assertEquals(setOf(first, second), viewModel.selection.ids.value)
        }

    @Test
    fun `a second press while the first is under way sends nothing more`() =
        runTest {
            trashReply = MockResponse().setResponseCode(204).setHeadersDelay(300, TimeUnit.MILLISECONDS)
            val viewModel = viewModel()
            viewModel.selection.toggle(first)

            viewModel.trashSelection()
            viewModel.trashSelection()
            viewModel.state.await { !it.trashing }

            assertEquals(1, trashRequests.size)
        }
}
