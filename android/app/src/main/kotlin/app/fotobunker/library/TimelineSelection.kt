package app.fotobunker.library

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** The most photos picked at once; at 16 bytes an id the saved state stays near 80 KB. */
const val MAX_SELECTION = 5_000

/**
 * The photos picked in a grid. Kept in the saved state, so a rotation or a process restart keeps the selection.
 * Ids are stored as two longs each (16 bytes, not about 85 as text), because two screens keep one and Android's limit
 * for everything the app saves is about 1 MB.
 */
class TimelineSelection(
    private val handle: SavedStateHandle,
) {
    private val mutableIds = MutableStateFlow(decode(handle.get<LongArray>(KEY)))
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

    /** Drops a photo that no longer exists, so it is neither counted nor sent. */
    fun remove(id: String) {
        if (id in mutableIds.value) set(mutableIds.value - id)
    }

    /** Drops photos that no longer exist, or that were just moved to the trash. */
    fun removeAll(ids: Collection<String>) {
        val remaining = mutableIds.value - ids.toSet()
        if (remaining.size != mutableIds.value.size) set(remaining)
    }

    fun clear() = set(emptySet())

    private fun set(ids: Set<String>) {
        mutableIds.value = ids
        handle[KEY] = encode(ids)
    }

    private companion object {
        // A new name: the old one held a list of strings, which a restored process could not read as longs.
        const val KEY = "selectionIds"

        fun encode(ids: Set<String>): LongArray {
            val longs = LongArray(ids.size * 2)
            ids.forEachIndexed { index, id ->
                val uuid = UUID.fromString(id)
                longs[index * 2] = uuid.mostSignificantBits
                longs[index * 2 + 1] = uuid.leastSignificantBits
            }
            return longs
        }

        fun decode(longs: LongArray?): Set<String> {
            val source = longs ?: return emptySet()
            return (0 until source.size / 2).mapTo(LinkedHashSet()) { UUID(source[it * 2], source[it * 2 + 1]).toString() }
        }
    }
}
