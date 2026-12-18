package app.fotobunker.albums

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AddToAlbumViewModelTest {
    private val server = MockWebServer()
    private lateinit var viewModel: AddToAlbumViewModel
    private var added = false
    private var created = false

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
    fun `a successful add calls onAdded`() {
        server.enqueue(MockResponse().setResponseCode(204))

        viewModel.add(ALBUM_ID, listOf(MEDIA_A, MEDIA_B)) { added = true }
        viewModel.state.await { !it.working }

        assertTrue(added)
        assertEquals(null, viewModel.state.value.addFailure)
    }

    @Test
    fun `a failed add keeps the failure and does not call onAdded`() {
        server.enqueue(errorResponse(404))

        viewModel.add(ALBUM_ID, listOf(MEDIA_A)) { added = true }
        val state = viewModel.state.await { !it.working }

        assertFalse(added)
        assertEquals(AlbumFailure.NotFound, state.addFailure)
    }

    @Test
    fun `when the add fails after the album was made, a retry adds to that album and creates nothing more`() {
        server.enqueue(albumResponse(code = 201))
        server.enqueue(errorResponse(500))
        server.enqueue(MockResponse().setResponseCode(204))

        viewModel.createAndAdd("Summer", listOf(MEDIA_A), onCreated = { created = true }, onAdded = { added = true })
        val failed = viewModel.state.await { !it.working }

        assertTrue(created)
        assertFalse(added)
        assertEquals(AlbumFailure.Server, failed.addFailure)
        assertEquals(listOf(ALBUM_ID), failed.albums?.map { it.id })

        viewModel.add(ALBUM_ID, listOf(MEDIA_A)) { added = true }
        viewModel.state.await { !it.working && it.addFailure == null }

        assertTrue(added)
        assertEquals(
            listOf("POST /api/v1/albums", "POST /api/v1/albums/$ALBUM_ID/media", "POST /api/v1/albums/$ALBUM_ID/media"),
            requests(),
        )
    }

    private fun requests() = (1..server.requestCount).map { server.takeRequest().let { "${it.method} ${it.path}" } }
}
