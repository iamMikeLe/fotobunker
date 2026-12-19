package app.fotobunker.trash

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.ApiModule
import app.fotobunker.api.generated.model.Role
import app.fotobunker.library.LibraryRefresh
import app.fotobunker.session.InMemorySessionStore
import app.fotobunker.session.Session
import coil3.ImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class TrashViewModelTest {
    private val server = MockWebServer()
    private val refresh = LibraryRefresh()
    private val id = "11111111-1111-4111-8111-111111111111"
    private lateinit var viewModel: TrashViewModel

    @Before
    fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server.start()
        val session = Session(server.url("/").toString(), "access", "refresh", UUID.randomUUID(), Role.USER)
        val repository = TrashRepository(ApiClientFactory(OkHttpClient(), ApiModule.provideJson()), InMemorySessionStore(session))
        // The loader is only handed to the thumbnails, which these tests never draw.
        val imageLoader = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ImageLoader::class.java)) { _, _, _ -> null } as ImageLoader
        viewModel = TrashViewModel(repository, refresh, imageLoader)
    }

    @After
    fun stop() {
        server.shutdown()
        Dispatchers.resetMain()
    }

    // The repository talks to a real local server on other threads, so the state is awaited in real time.
    private suspend fun await(condition: (TrashUiState) -> Boolean) =
        withContext(Dispatchers.Default) { withTimeout(5_000) { viewModel.state.first(condition) } }

    private val restoredJson =
        """{"id":"$id","kind":"photo","sha256":"${"a".repeat(64)}","bytes":10,"originalBytes":20,"width":4,"height":3,
        "durationMs":null,"takenAt":"2025-03-31T11:30:00Z","timezone":null,"mime":"image/jpeg","hdr":false,"preset":null,
        "gps":null,"createdAt":"2025-04-01T00:00:00Z","deletedAt":null}"""

    @Test
    fun `a restored item leaves the list and the library is told to refresh`() =
        runTest {
            server.enqueue(MockResponse().setBody(restoredJson))

            viewModel.restore(id)
            await { id in it.restoredIds }

            assertEquals(setOf(id), viewModel.state.value.restoredIds)
            assertFalse(viewModel.state.value.restoreFailed)
            assertEquals(1, refresh.version.value)
        }

    @Test
    fun `an item the server no longer has is treated as gone, without an error`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(404).setBody("""{"code":"not_found","message":"gone"}"""))

            viewModel.restore(id)
            await { id in it.restoredIds }

            assertFalse(viewModel.state.value.restoreFailed)
            assertEquals(0, refresh.version.value)
        }

    @Test
    fun `any other failure keeps the item and says the restore failed, and the next try clears it`() =
        runTest {
            server.enqueue(MockResponse().setResponseCode(500).setBody("""{"code":"internal","message":"boom"}"""))
            server.enqueue(MockResponse().setBody(restoredJson))

            viewModel.restore(id)
            await { it.restoreFailed }
            assertEquals(emptySet<String>(), viewModel.state.value.restoredIds)

            viewModel.restore(id)
            await { id in it.restoredIds }
            assertFalse(viewModel.state.value.restoreFailed)
        }

    @Test
    fun `a restore answered with something that is not Fotobunker JSON says the restore failed`() =
        runTest {
            server.enqueue(MockResponse().setBody("<html>sign in to the network</html>"))

            viewModel.restore(id)
            await { it.restoreFailed }

            assertEquals(emptySet<String>(), viewModel.state.value.restoredIds)
            assertEquals(0, refresh.version.value)
        }
}
