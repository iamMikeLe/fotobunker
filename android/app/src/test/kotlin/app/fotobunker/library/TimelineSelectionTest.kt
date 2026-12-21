package app.fotobunker.library

import android.os.Bundle
import android.os.Parcel
import androidx.lifecycle.SavedStateHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

private const val A = "11111111-1111-4111-8111-111111111111"
private const val B = "22222222-2222-4222-8222-222222222222"

/** A distinct UUID for each number; the selection keeps its ids as UUIDs. */
private fun id(number: Int) = UUID(number.toLong(), number * 31L).toString()

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TimelineSelectionTest {
    @Test
    fun `toggling selects, counts and deselects`() {
        val selection = TimelineSelection(SavedStateHandle())

        selection.toggle(A)
        selection.toggle(B)
        assertEquals(setOf(A, B), selection.ids.value)
        assertEquals(2, selection.count)
        assertTrue(selection.isSelecting)

        selection.toggle(A)
        assertEquals(setOf(B), selection.ids.value)
        selection.toggle(B)
        assertFalse(selection.isSelecting)
    }

    @Test
    fun `clear empties the selection`() {
        val selection = TimelineSelection(SavedStateHandle())
        selection.toggle(A)
        selection.toggle(B)

        selection.clear()

        assertEquals(emptySet<String>(), selection.ids.value)
        assertEquals(0, selection.count)
    }

    @Test
    fun `remove drops one id and leaves the rest, also in the saved state`() {
        val handle = SavedStateHandle()
        val selection = TimelineSelection(handle)
        selection.toggle(A)
        selection.toggle(B)

        selection.remove(A)
        selection.remove(id(99))

        assertEquals(setOf(B), selection.ids.value)
        assertEquals(setOf(B), TimelineSelection(restoredFrom(handle)).ids.value)
    }

    @Test
    fun `the selection survives a rotation and a process restart in order`() {
        val first = SavedStateHandle()
        TimelineSelection(first).apply {
            toggle(B)
            toggle(A)
        }

        val restored = TimelineSelection(restoredFrom(first))

        assertEquals(listOf(B, A), restored.ids.value.toList())
    }

    @Test
    fun `the selection stops growing at the cap`() {
        val selection = TimelineSelection(SavedStateHandle())

        repeat(MAX_SELECTION + 5) { selection.toggle(id(it)) }

        assertEquals(MAX_SELECTION, selection.count)
        assertTrue(selection.isFull)
        selection.toggle(id(0))
        assertFalse(selection.isFull)
    }

    @Test
    fun `a full selection takes under 100 KB of saved state`() {
        val handle = SavedStateHandle()
        val selection = TimelineSelection(handle)
        repeat(MAX_SELECTION) { selection.toggle(id(it)) }

        val parcel = Parcel.obtain()
        try {
            Bundle().apply { putAll(handle.savedStateProvider().saveState()) }.writeToParcel(parcel, 0)
            val bytes = parcel.dataSize()
            println("saved selection of $MAX_SELECTION ids: $bytes bytes")
            assertTrue("took $bytes bytes", bytes < 100_000)
        } finally {
            parcel.recycle()
        }
    }

    private fun restoredFrom(handle: SavedStateHandle): SavedStateHandle {
        val parcel = Parcel.obtain()
        try {
            Bundle().apply { putAll(handle.savedStateProvider().saveState()) }.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            val bundle = Bundle.CREATOR.createFromParcel(parcel)
            bundle.classLoader = javaClass.classLoader
            return SavedStateHandle.createHandle(bundle, null)
        } finally {
            parcel.recycle()
        }
    }

    @Test
    fun `removing many drops only those that are selected`() {
        val selection = TimelineSelection(SavedStateHandle())
        selection.toggle(A)
        selection.toggle(B)

        selection.removeAll(listOf(A, "33333333-3333-4333-8333-333333333333"))

        assertEquals(setOf(B), selection.ids.value)
    }
}
