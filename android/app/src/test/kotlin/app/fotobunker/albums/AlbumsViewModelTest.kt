package app.fotobunker.albums

import coil3.ImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AlbumsViewModelTest {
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

    private fun viewModel() = AlbumsViewModel(repositoryFor(server), ImageLoader.Builder(RuntimeEnvironment.getApplication()).build())

    @Test
    fun `a created album is reported until the screen has handled it`() {
        server.enqueue(albumResponse(name = "Summer"))
        val viewModel = viewModel()

        viewModel.create("Summer")
        val created = viewModel.state.await { it.created }

        assertEquals(listOf("Summer"), created.albums?.map { it.name })
        assertFalse(created.creating)
        viewModel.createHandled()
        assertFalse(viewModel.state.value.created)
    }

    @Test
    fun `a failed create keeps the failure and is not reported as created`() {
        server.enqueue(errorResponse(500))
        val viewModel = viewModel()

        viewModel.create("Summer")
        val state = viewModel.state.await { !it.creating && it.createFailure != null }

        assertEquals(AlbumFailure.Server, state.createFailure)
        assertFalse(state.created)
        assertNull(state.albums)
    }

    @Test
    fun `a second create while the first is running makes no second album`() {
        server.enqueue(albumResponse(name = "Summer").setHeadersDelay(300, TimeUnit.MILLISECONDS))
        val viewModel = viewModel()

        viewModel.create("Summer")
        viewModel.create("Summer")
        viewModel.state.await { it.created }

        assertEquals(1, server.requestCount)
        assertTrue(
            viewModel.state.value.albums
                ?.size == 1,
        )
    }
}
