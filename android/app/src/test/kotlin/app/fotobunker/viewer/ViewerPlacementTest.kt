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

    // Items after the ones a test cares about, so the search has gone one page past the saved position.
    private val pages = List(PLACEMENT_EXTRA_ITEMS + 1) { "later$it" }

    @Test
    fun `the photo that was on screen is found where it is now`() {
        assertEquals(Placement.Found(2), place("c", 1, listOf("a", "b", "c", "d")))
    }

    @Test
    fun `a deleted photo in the middle gives way to the one now at its position`() {
        assertEquals(Placement.Found(2), place("c", 2, listOf("a", "b", "d", "e") + pages))
    }

    @Test
    fun `the newest photo deleted gives way to the next newest`() {
        assertEquals(Placement.Found(0), place("a", 0, listOf("b", "c") + pages))
    }

    @Test
    fun `new uploads pushing the photo down are found on the page after the saved position`() {
        val firstPage = List(PLACEMENT_EXTRA_ITEMS) { "new$it" }
        assertEquals(Placement.NeedMore, place("target", 3, firstPage))
        assertEquals(Placement.Found(PLACEMENT_EXTRA_ITEMS), place("target", 3, firstPage + "target"))
    }

    @Test
    fun `a photo that is really gone is given up on only after that extra page`() {
        val loaded = List(3 + PLACEMENT_EXTRA_ITEMS) { "p$it" }
        assertEquals(Placement.NeedMore, place("gone", 3, loaded))
        assertEquals(Placement.Found(3), place("gone", 3, loaded + "one more"))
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
    fun `a photo further on is found as soon as its page has loaded`() {
        assertEquals(Placement.NeedMore, place("p8", 8, listOf("p0", "p1")))
        assertEquals(Placement.Found(8), place("p8", 8, List(9) { "p$it" }))
    }

    @Test
    fun `a page that fails to load while searching is an error and not a spinner`() {
        assertEquals(Placement.Failed, place("gone", 9, listOf("a"), failed = true))
        assertEquals(Placement.NeedMore, place("gone", 9, listOf("a")))
        assertEquals(Placement.Failed, place("gone", null, listOf("a"), failed = true))
    }

    @Test
    fun `a failed load still shows the neighbour of a deleted photo when there is one`() {
        assertEquals(Placement.Found(1), place("gone", 1, listOf("a", "b", "c"), failed = true))
    }

    @Test
    fun `only a list that has more to load is asked for its next page`() {
        assertTrue(needsNextPage(Placement.NeedMore, 5))
        assertFalse(needsNextPage(Placement.NeedMore, 0))
        assertFalse(needsNextPage(Placement.Failed, 5))
        assertFalse(needsNextPage(Placement.Found(1), 5))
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
