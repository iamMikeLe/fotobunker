package app.fotobunker.viewer

import androidx.paging.LoadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ViewerPlacementTest {
    private fun place(
        id: String,
        index: Int?,
        ids: List<String?>,
        endReached: Boolean = false,
        failed: Boolean = false,
    ) = resolvePlacement(id, index, ids, endReached, failed)

    @Test
    fun `the photo that was on screen is found where it is now`() {
        assertEquals(Placement.Found(2), place("c", 1, listOf("a", "b", "c", "d")))
    }

    @Test
    fun `a deleted photo in the middle gives way to the one now at its position`() {
        assertEquals(Placement.Found(2), place("c", 2, listOf("a", "b", "d", "e")))
    }

    @Test
    fun `the newest photo deleted gives way to the next newest`() {
        assertEquals(Placement.Found(0), place("a", 0, listOf("b", "c")))
    }

    @Test
    fun `the oldest photo deleted gives way to the one before it`() {
        assertEquals(Placement.Found(1), place("c", 2, listOf("a", "b"), endReached = true))
    }

    @Test
    fun `the last photo deleted closes the viewer`() {
        assertEquals(Placement.Close, place("a", 0, emptyList(), endReached = true))
    }

    @Test
    fun `the search stops at the saved position instead of loading the whole library`() {
        val loaded = List(6) { "p$it" }
        assertEquals(Placement.NeedMore, place("gone", 9, loaded))
        assertEquals(Placement.Found(9), place("gone", 9, loaded + List(4) { "q$it" }))
    }

    @Test
    fun `a photo further on is found as soon as its page has loaded`() {
        assertEquals(Placement.NeedMore, place("p8", 8, listOf("p0", "p1")))
        assertEquals(Placement.Found(8), place("p8", 8, List(9) { "p$it" }))
    }

    @Test
    fun `an album is placed the same way`() {
        assertEquals(Placement.Found(1), place("album-photo-2", 1, listOf("album-photo-1", "album-photo-3")))
    }

    @Test
    fun `a page that fails to load while searching is an error and not a spinner`() {
        assertEquals(Placement.Failed, place("gone", 9, listOf("a"), failed = true))
        assertEquals(Placement.NeedMore, place("gone", 9, listOf("a")))
    }

    @Test
    fun `a failed load does not hide a photo that was already found`() {
        assertEquals(Placement.Found(0), place("a", 0, listOf("a"), failed = true))
    }

    @Test
    fun `a photo opened for the first time that is not in the list ends with the viewer closed`() {
        assertEquals(Placement.NeedMore, place("x", null, listOf("a")))
        assertEquals(Placement.Close, place("x", null, listOf("a"), endReached = true))
    }

    @Test
    fun `placeholders that have not loaded are skipped`() {
        assertEquals(Placement.Found(2), place("c", 2, listOf(null, "b", "c")))
    }

    @Test
    fun `a failed first page or a failed next page counts as a failed load`() {
        val error = LoadState.Error(IOException("offline"))
        assertTrue(loadFailed(error, LoadState.NotLoading(false)))
        assertTrue(loadFailed(LoadState.NotLoading(false), error))
        assertFalse(loadFailed(LoadState.Loading, LoadState.NotLoading(true)))
    }
}
