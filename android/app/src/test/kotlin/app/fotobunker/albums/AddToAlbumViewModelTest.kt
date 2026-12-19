package app.fotobunker.albums

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class AddToAlbumViewModelTest {
    private val server = MockWebServer()
    private lateinit var viewModel: AddToAlbumViewModel

    @Before
    fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server.start()
        viewModel = AddToAlbumViewModel(repositoryFor(server))
    }

    @After
    fun stop() {
        server.shutdown()
        Dispatchers.resetMain()
    }

    @Test
    fun `a successful add is reported in the state`() {
        server.enqueue(MockResponse().setResponseCode(204))

        viewModel.add(ALBUM_ID, listOf(MEDIA_A, MEDIA_B))
        val state = viewModel.state.await { it.added }

        assertFalse(state.working)
        assertEquals(null, state.addFailure)
    }

    @Test
    fun `a failed add keeps the failure and is not reported as added`() {
        server.enqueue(errorResponse(404))

        viewModel.add(ALBUM_ID, listOf(MEDIA_A))
        val state = viewModel.state.await { !it.working }

        assertFalse(state.added)
        assertEquals(AlbumFailure.NotFound, state.addFailure)
    }

    @Test
    fun `when the add fails after the album was made, a retry adds to that album and creates nothing more`() {
        server.enqueue(albumResponse(code = 201))
        server.enqueue(errorResponse(500))
        server.enqueue(MockResponse().setResponseCode(204))

        viewModel.createAndAdd("Summer", listOf(MEDIA_A))
        val failed = viewModel.state.await { !it.working }

        assertEquals(ALBUM_ID, failed.createdAlbumId)
        assertFalse(failed.added)
        assertEquals(AlbumFailure.Server, failed.addFailure)
        assertEquals(listOf(ALBUM_ID), failed.albums?.map { it.id })

        // A screen recreated by a rotation can ask to create again; the state already knows the album.
        viewModel.createAndAdd("Summer", listOf(MEDIA_A))
        viewModel.state.await { it.added }

        assertEquals(
            listOf("POST /api/v1/albums", "POST /api/v1/albums/$ALBUM_ID/media", "POST /api/v1/albums/$ALBUM_ID/media"),
            requests(),
        )
    }

    @Test
    fun `a list that already holds the new album does not make the create reply add it twice`() {
        // The calls can reach the server in either order, so the answers are chosen by request, not queued.
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) =
                    when {
                        request.method == "GET" ->
                            MockResponse().setBody(
                                """{"albums":[{"id":"$ALBUM_ID","name":"Summer","coverMediaId":null,"mediaCount":0,"createdAt":"2025-04-01T00:00:00Z"}]}""",
                            )
                        request.path.orEmpty().endsWith("/media") -> MockResponse().setResponseCode(204)
                        else -> albumResponse(code = 201).setHeadersDelay(500, TimeUnit.MILLISECONDS)
                    }
            }

        viewModel.createAndAdd("Summer", listOf(MEDIA_A))
        viewModel.load()
        val done = viewModel.state.await { it.added }

        assertEquals(listOf(ALBUM_ID), done.albums?.map { it.id })
    }

    @Test
    fun `the created and added outcomes stay in the state until the dialog is reset`() {
        server.enqueue(albumResponse(code = 201))
        server.enqueue(MockResponse().setResponseCode(204))

        viewModel.createAndAdd("Summer", listOf(MEDIA_A))
        val done = viewModel.state.await { it.added }

        assertEquals(ALBUM_ID, done.createdAlbumId)

        viewModel.reset()

        assertEquals(AddToAlbumUiState(), viewModel.state.value)
    }

    @Test
    fun `resetting while the list loads drops the late answer`() {
        server.enqueue(
            MockResponse().setBody("""{"albums":[]}""").setBodyDelay(300, TimeUnit.MILLISECONDS),
        )

        viewModel.load()
        server.takeRequest()
        viewModel.reset()
        // Waits for the cancelled load to finish; had it not been cancelled it would finish with the late answer.
        runBlocking {
            viewModel.viewModelScope.coroutineContext[Job]
                ?.children
                ?.toList()
                ?.forEach { it.join() }
        }

        assertNull(viewModel.state.value.albums)
    }

    private fun requests() = (1..server.requestCount).map { server.takeRequest().let { "${it.method} ${it.path}" } }
}
