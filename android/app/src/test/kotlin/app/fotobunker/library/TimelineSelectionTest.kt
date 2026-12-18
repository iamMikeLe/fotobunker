package app.fotobunker.library

import androidx.lifecycle.SavedStateHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineSelectionTest {
    @Test
    fun `toggling selects, counts and deselects`() {
        val selection = TimelineSelection(SavedStateHandle())

        selection.toggle("a")
        selection.toggle("b")
        assertEquals(setOf("a", "b"), selection.ids.value)
        assertEquals(2, selection.count)
        assertTrue(selection.isSelecting)

        selection.toggle("a")
        assertEquals(setOf("b"), selection.ids.value)
        selection.toggle("b")
        assertFalse(selection.isSelecting)
    }

    @Test
    fun `clear empties the selection`() {
        val selection = TimelineSelection(SavedStateHandle())
        selection.toggle("a")
        selection.toggle("b")

        selection.clear()

        assertEquals(emptySet<String>(), selection.ids.value)
        assertEquals(0, selection.count)
    }

    @Test
    fun `the selection survives a rotation through the saved state`() {
        val first = SavedStateHandle()
        TimelineSelection(first).apply {
            toggle("a")
            toggle("b")
        }

        // The system hands the saved values to the new handle after a rotation.
        val restored = TimelineSelection(SavedStateHandle(first.keys().associateWith { first.get<Any>(it) }))

        assertEquals(setOf("a", "b"), restored.ids.value)
    }

    @Test
    fun `the selection stops growing at the cap`() {
        val selection = TimelineSelection(SavedStateHandle())

        repeat(MAX_SELECTION + 5) { selection.toggle("id-$it") }

        assertEquals(MAX_SELECTION, selection.count)
        assertTrue(selection.isFull)
        selection.toggle("id-0")
        assertFalse(selection.isFull)
    }
}
