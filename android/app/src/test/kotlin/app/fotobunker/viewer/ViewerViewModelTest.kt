package app.fotobunker.viewer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ViewerViewModelTest {
    private class FakeRepository(
        var failure: IOException? = null,
    ) : ViewerGateway {
        val deleted = mutableListOf<String>()

        override suspend fun serverAddress() = "http://localhost:3000"

        override suspend fun delete(id: String) {
            failure?.let { throw it }
            deleted += id
        }
    }

    @Before
    fun setMainDispatcher() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun resetMainDispatcher() = Dispatchers.resetMain()

    @Test
    fun `a delete that works reports the item as removed`() {
        val repository = FakeRepository()
        val viewModel = ViewerViewModel(repository)
        val removed = mutableListOf<String>()
        viewModel.delete("a") { removed += it }
        assertEquals(listOf("a"), repository.deleted)
        assertEquals(listOf("a"), removed)
        assertNull(viewModel.state.value.deleteFailed)
        assertFalse(viewModel.state.value.deleting)
    }

    @Test
    fun `a delete that fails keeps the item and shows a message until it is dismissed`() {
        val viewModel = ViewerViewModel(FakeRepository(IOException("offline")))
        val removed = mutableListOf<String>()
        viewModel.delete("a") { removed += it }
        assertTrue(removed.isEmpty())
        assertEquals("a", viewModel.state.value.deleteFailed)
        assertFalse(viewModel.state.value.deleting)
        viewModel.dismissDeleteFailure()
        assertNull(viewModel.state.value.deleteFailed)
    }

    @Test
    fun `the server address is read for the image requests`() {
        assertEquals("http://localhost:3000", ViewerViewModel(FakeRepository()).state.value.serverAddress)
    }

    @Test
    fun `each video keeps its own place`() {
        val viewModel = ViewerViewModel(FakeRepository())
        viewModel.saveVideoResume("a", VideoResume(12_000, playing = true))
        viewModel.saveVideoResume("b", VideoResume(3_000, playing = false))
        assertEquals(VideoResume(12_000, playing = true), viewModel.videoResume("a"))
        assertEquals(VideoResume(3_000, playing = false), viewModel.videoResume("b"))
        assertNull(viewModel.videoResume("c"))
    }

    @Test
    fun `a video that was swiped away starts from the beginning next time`() {
        val viewModel = ViewerViewModel(FakeRepository())
        viewModel.saveVideoResume("a", VideoResume(12_000, playing = true))
        viewModel.saveVideoResume("a", null)
        assertNull(viewModel.videoResume("a"))
    }

    @Test
    fun `a deleted video is forgotten`() {
        val viewModel = ViewerViewModel(FakeRepository())
        viewModel.saveVideoResume("a", VideoResume(12_000, playing = true))
        viewModel.delete("a") {}
        assertNull(viewModel.videoResume("a"))
    }
}
