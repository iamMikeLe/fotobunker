package app.fotobunker.albums

import androidx.lifecycle.SavedStateHandle
import app.fotobunker.library.LibraryRefresh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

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
    fun `a remove that fails partway reloads the album and keeps the selection`() {
        server.enqueue(albumResponse(count = 3))
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(errorResponse(500))
        server.enqueue(albumResponse(count = 2))
        val viewModel =
            AlbumDetailViewModel(SavedStateHandle(mapOf("albumId" to ALBUM_ID)), repositoryFor(server), LibraryRefresh()) {
                error("no images in this test")
            }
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
                "DELETE /api/v1/albums/$ALBUM_ID/media/$MEDIA_A",
                "DELETE /api/v1/albums/$ALBUM_ID/media/$MEDIA_B",
                "GET /api/v1/albums/$ALBUM_ID",
            ),
            paths,
        )
    }

    @Test
    fun `a rename is reported in the state until the screen has handled it`() {
        server.enqueue(albumResponse(count = 1))
        server.enqueue(albumResponse(name = "Autumn", count = 1))
        val viewModel =
            AlbumDetailViewModel(SavedStateHandle(mapOf("albumId" to ALBUM_ID)), repositoryFor(server), LibraryRefresh()) {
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
            AlbumDetailViewModel(SavedStateHandle(mapOf("albumId" to ALBUM_ID)), repositoryFor(server), LibraryRefresh()) {
                error("no images in this test")
            }
        viewModel.state.await { it.album != null }

        viewModel.rename("Autumn")
        val state = viewModel.state.await { !it.working && it.actionFailure != null }

        assertEquals(false, state.renamed)
    }

    private fun viewModel(refresh: LibraryRefresh) =
        AlbumDetailViewModel(SavedStateHandle(mapOf("albumId" to ALBUM_ID)), repositoryFor(server), refresh) { error("no images") }

    @Test
    fun `an item moved to the trash asks the library to refresh and reads the album again`() {
        server.enqueue(albumResponse(count = 2))
        server.enqueue(albumResponse(count = 1))
        val refresh = LibraryRefresh()
        val viewModel = viewModel(refresh)
        viewModel.state.await { it.album?.mediaCount == 2 }

        viewModel.itemDeleted(MEDIA_A)

        assertEquals(1, refresh.version.value)
        viewModel.state.await { it.album?.mediaCount == 1 }
        assertEquals(2, server.requestCount)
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
    fun `a change made elsewhere reads the album again, once`() {
        server.enqueue(albumResponse(count = 2))
        server.enqueue(albumResponse(count = 1))
        val refresh = LibraryRefresh()
        val viewModel = viewModel(refresh)
        viewModel.state.await { it.album?.mediaCount == 2 }

        refresh.requestAlbums()

        viewModel.state.await { it.album?.mediaCount == 1 }
        assertEquals(2, server.requestCount)
        assertEquals(0, refresh.version.value)
    }
}
