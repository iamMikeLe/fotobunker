package app.fotobunker.upload.freespace

import androidx.lifecycle.SavedStateHandle

/**
 * Where a removal stands, kept in the saved state so that it survives the app being ended while the system prompt is
 * open. Only ids and small numbers go in: a thousand files are 8 KB, far below the limit of about 1 MB that the
 * system puts on saved state. The files themselves are looked up again when the app comes back.
 */
internal class RemovalProgress(
    private val saved: SavedStateHandle,
) {
    /** The files that were offered, in the order of the prompts; empty when no removal is under way. */
    var ids: List<Long>
        get() = saved.get<LongArray>(IDS)?.toList().orEmpty()
        set(value) = saved.set(IDS, value.toLongArray())

    var mode: RemovalMode
        get() = saved.get<String>(MODE)?.let { name -> RemovalMode.entries.firstOrNull { it.name == name } } ?: RemovalMode.DELETE
        set(value) = saved.set(MODE, value.name)

    /** The batch the open prompt is about (Android 11 and later). */
    var batch: Int
        get() = saved.get<Int>(BATCH) ?: 0
        set(value) = saved.set(BATCH, value)

    /** The file the open prompt is about (Android 10). */
    var currentId: Long
        get() = saved.get<Long>(CURRENT_ID) ?: 0L
        set(value) = saved.set(CURRENT_ID, value)

    val isUnderWay: Boolean get() = ids.isNotEmpty()

    fun clear() {
        listOf(IDS, MODE, BATCH, CURRENT_ID).forEach { saved.remove<Any>(it) }
    }

    private companion object {
        const val IDS = "freeSpace.ids"
        const val MODE = "freeSpace.mode"
        const val BATCH = "freeSpace.batch"
        const val CURRENT_ID = "freeSpace.currentId"
    }
}
