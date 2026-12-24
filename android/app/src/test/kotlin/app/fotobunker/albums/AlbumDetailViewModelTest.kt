package app.fotobunker.albums

import androidx.lifecycle.SavedStateHandle
import app.fotobunker.library.LibraryRefresh
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class AlbumDetailViewModelTest {
    private val server = MockWebServer()

    @Before
    fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server.start()
    }

    @After
    fun stop() {
        server.shutdown()
        Dispatchers.resetMain()
    }

    @Test
    fun `a failed remove reloads the album and keeps the selection`() {
        server.enqueue(albumResponse(count = 3))
        server.enqueue(errorResponse(500))
        server.enqueue(albumResponse(count = 2))
        val viewModel = viewModel(LibraryRefresh())
        viewModel.state.await { it.album?.mediaCount == 3 }
        listOf(MEDIA_A, MEDIA_B, MEDIA_C).forEach(viewModel.selection::toggle)

        viewModel.removeSelection()
        val state = viewModel.state.await { !it.working && it.album?.mediaCount == 2 }

        assertEquals(AlbumFailure.Server, state.actionFailure)
        assertEquals(setOf(MEDIA_A, MEDIA_B, MEDIA_C), viewModel.selection.ids.value)
        val paths = (1..server.requestCount).map { server.takeRequest().let { "${it.method} ${it.path}" } }
        assertEquals(
            listOf(
                "GET /api/v1/albums/$ALBUM_ID",
                "POST /api/v1/albums/$ALBUM_ID/media/remove",
                "GET /api/v1/albums/$ALBUM_ID",
            ),
            paths,
        )
    }

    @Test
    fun `a failure in the second batch reloads the album and keeps the whole selection`() {
        val ids = List(501) { UUID.randomUUID().toString() }
        server.enqueue(albumResponse(count = 501))
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(errorResponse(500))
        server.enqueue(albumResponse(count = 1))
        val viewModel = viewModel(LibraryRefresh())
        viewModel.state.await { it.album?.mediaCount == 501 }
        ids.forEach(viewModel.selection::toggle)

        viewModel.removeSelection()
        val state = viewModel.state.await { !it.working && it.album?.mediaCount == 1 }

        assertEquals(AlbumFailure.Server, state.actionFailure)
        // The 500 that were removed stay selected too; the selection is only cleared on full success.
        assertEquals(ids.toSet(), viewModel.selection.ids.value)
        assertEquals(listOf("GET", "POST", "POST", "GET"), (1..server.requestCount).map { server.takeRequest().method })
    }

    @Test
    fun `removing 1200 selected items takes three requests and one album read`() {
        val ids = List(1200) { UUID.randomUUID().toString() }
        server.enqueue(albumResponse(count = 1200))
        repeat(3) { server.enqueue(MockResponse().setResponseCode(204)) }
        server.enqueue(albumResponse(count = 0))
        val viewModel = viewModel(LibraryRefresh())
        viewModel.state.await { it.album?.mediaCount == 1200 }
        ids.forEach(viewModel.selection::toggle)

        viewModel.removeSelection()
        viewModel.state.await { !it.working && it.album?.mediaCount == 0 }

        assertEquals(emptySet<String>(), viewModel.selection.ids.value)
        val requests = (1..server.requestCount).map { server.takeRequest() }
        assertEquals(
            listOf("GET") + List(3) { "POST" } + "GET",
            requests.map { it.method },
        )
        assertEquals(List(3) { "/api/v1/albums/$ALBUM_ID/media/remove" }, requests.subList(1, 4).map { it.path })
        val sent = requests.subList(1, 4).map { Regex("[0-9a-f]{8}-[0-9a-f-]{27}").findAll(it.body.readUtf8()).count() }
        assertEquals(listOf(500, 500, 200), sent)
    }

    @Test
    fun `a rename is reported in the state until the screen has handled it`() {
        server.enqueue(albumResponse(count = 1))
        server.enqueue(albumResponse(name = "Autumn", count = 1))
        val viewModel =
            AlbumDetailViewModel(
                SavedStateHandle(mapOf("albumId" to ALBUM_ID)),
                repositoryFor(server),
                LibraryRefresh(),
                timelineRepositoryFor(server),
            ) {
                error("no images in this test")
            }
        viewModel.state.await { it.album != null }

        viewModel.rename("Autumn")
        val renamed = viewModel.state.await { it.renamed }

        assertEquals("Autumn", renamed.album?.name)

        viewModel.renameHandled()

        assertEquals(false, viewModel.state.value.renamed)
    }

    @Test
    fun `a failed rename is not reported as renamed`() {
        server.enqueue(albumResponse(count = 1))
        server.enqueue(errorResponse(500))
        val viewModel =
            AlbumDetailViewModel(
                SavedStateHandle(mapOf("albumId" to ALBUM_ID)),
                repositoryFor(server),
                LibraryRefresh(),
                timelineRepositoryFor(server),
            ) {
                error("no images in this test")
            }
        viewModel.state.await { it.album != null }

        viewModel.rename("Autumn")
        val state = viewModel.state.await { !it.working && it.actionFailure != null }

        assertEquals(false, state.renamed)
    }

    private fun viewModel(refresh: LibraryRefresh) =
        AlbumDetailViewModel(
            SavedStateHandle(mapOf("albumId" to ALBUM_ID)),
            repositoryFor(server),
            refresh,
            timelineRepositoryFor(server),
        ) {
            error("no images")
        }

    @Test
    fun `an item moved to the trash is passed on to the library and the album is read again`() {
        server.enqueue(albumResponse(count = 2))
        server.enqueue(albumResponse(count = 1))
        val refresh = LibraryRefresh()
        val passedOn = mutableListOf<String>()
        val collecting = CoroutineScope(Dispatchers.Unconfined).launch { refresh.deleted.collect { passedOn += it } }
        val viewModel = viewModel(refresh)
        viewModel.state.await { it.album?.mediaCount == 2 }

        viewModel.itemDeleted(MEDIA_A)

        assertEquals(listOf(MEDIA_A), passedOn)
        assertEquals(0, refresh.version.value)
        viewModel.state.await { it.album?.mediaCount == 1 }
        collecting.cancel()
    }

    @Test
    fun `an item moved to the trash is dropped from the selection`() {
        server.enqueue(albumResponse(count = 2))
        server.enqueue(albumResponse(count = 1))
        val viewModel = viewModel(LibraryRefresh())
        viewModel.selection.toggle(MEDIA_A)
        viewModel.selection.toggle(MEDIA_B)

        viewModel.itemDeleted(MEDIA_A)

        assertEquals(setOf(MEDIA_B), viewModel.selection.ids.value)
    }

    @Test
    fun `trashing the selection hides the items, tells the library once and reads the album once`() {
        server.enqueue(albumResponse(count = 3))
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(albumResponse(count = 1))
        val refresh = LibraryRefresh()
        val passedOn = mutableListOf<List<String>>()
        val collecting = CoroutineScope(Dispatchers.Unconfined).launch { refresh.deleted.collect { passedOn.add(it) } }
        val viewModel = viewModel(refresh)
        viewModel.state.await { it.album?.mediaCount == 3 }
        listOf(MEDIA_A, MEDIA_B, MEDIA_C).forEach(viewModel.selection::toggle)
        viewModel.selection.toggle(MEDIA_C)

        viewModel.trashSelection()
        viewModel.state.await { !it.working && it.album?.mediaCount == 1 }

        assertEquals(listOf(listOf(MEDIA_A, MEDIA_B).sorted()), passedOn.map { it.sorted() })
        assertEquals(emptySet<String>(), viewModel.selection.ids.value)
        assertEquals(0, viewModel.state.value.trashNotMoved)
        val paths = (1..server.requestCount).map { server.takeRequest().let { "${it.method} ${it.path}" } }
        assertEquals(
            listOf("GET /api/v1/albums/$ALBUM_ID", "POST /api/v1/media/trash", "GET /api/v1/albums/$ALBUM_ID"),
            paths,
        )
        collecting.cancel()
    }

    @Test
    fun `a failed trash keeps the photos selected and says how many were not moved`() {
        server.enqueue(albumResponse(count = 2))
        server.enqueue(errorResponse(500))
        val viewModel = viewModel(LibraryRefresh())
        viewModel.state.await { it.album != null }
        listOf(MEDIA_A, MEDIA_B).forEach(viewModel.selection::toggle)

        viewModel.trashSelection()
        val state = viewModel.state.await { !it.working && it.trashNotMoved > 0 }

        assertEquals(2, state.trashNotMoved)
        assertEquals(setOf(MEDIA_A, MEDIA_B), viewModel.selection.ids.value)
    }
}
