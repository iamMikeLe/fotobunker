package app.fotobunker.library

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The most photos picked at once; the saved state stays small enough for the system to keep. */
const val MAX_SELECTION = 5_000

/** The photos picked in a grid. Kept in the saved state, so a rotation or a process restart keeps the selection. */
class TimelineSelection(
    private val handle: SavedStateHandle,
) {
    private val mutableIds = MutableStateFlow(handle.get<ArrayList<String>>(KEY).orEmpty().toSet())
    val ids: StateFlow<Set<String>> = mutableIds.asStateFlow()

    val count: Int get() = mutableIds.value.size
    val isSelecting: Boolean get() = mutableIds.value.isNotEmpty()

    /** True at [MAX_SELECTION]: more photos can't be added until some are deselected. */
    val isFull: Boolean get() = mutableIds.value.size >= MAX_SELECTION

    /** Starts the selection on a long press, and adds or removes one tile on a tap while selecting. */
    fun toggle(id: String) {
        val current = mutableIds.value
        if (id in current) {
            set(current - id)
        } else if (!isFull) {
            set(current + id)
        }
    }

    fun clear() = set(emptySet())

    private fun set(ids: Set<String>) {
        mutableIds.value = ids
        handle[KEY] = ArrayList(ids)
    }

    private companion object {
        const val KEY = "selection"
    }
}
