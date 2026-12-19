package app.fotobunker.upload.freespace

import androidx.lifecycle.SavedStateHandle

/**
 * What a removal needs to survive the app being ended while the system prompt is open: the ids of the files the
 * system was asked about, the [mode], and whether a prompt was really open. Nothing more is asked after a restore
 * (the files are not compared with how they were checked any more), so this is only for counting and for the words
 * of the result. Ids and two small values only: a thousand files are 8 KB, far below the limit of about 1 MB that
 * the system puts on saved state.
 */
internal class RemovalProgress(
    private val saved: SavedStateHandle,
) {
    val isUnderWay: Boolean get() = saved.get<Boolean>(UNDER_WAY) == true

    var mode: RemovalMode
        get() = saved.get<String>(MODE)?.let { name -> RemovalMode.entries.firstOrNull { it.name == name } } ?: RemovalMode.DELETE
        set(value) = saved.set(MODE, value.name)

    /** The files the system was, or is being, asked about. */
    val asked: List<Long> get() = saved.get<LongArray>(ASKED)?.toList().orEmpty()

    /** A prompt was started and its answer has not come yet. */
    var promptOpen: Boolean
        get() = saved.get<Boolean>(PROMPT_OPEN) == true
        set(value) = saved.set(PROMPT_OPEN, value)

    fun begin(removalMode: RemovalMode) {
        mode = removalMode
        saved[UNDER_WAY] = true
    }

    fun ask(ids: List<Long>) {
        saved[ASKED] = (asked + ids).toLongArray()
    }

    fun clear() {
        listOf(UNDER_WAY, MODE, ASKED, PROMPT_OPEN).forEach { saved.remove<Any>(it) }
    }

    private companion object {
        const val UNDER_WAY = "freeSpace.underWay"
        const val MODE = "freeSpace.mode"
        const val ASKED = "freeSpace.asked"
        const val PROMPT_OPEN = "freeSpace.promptOpen"
    }
}
