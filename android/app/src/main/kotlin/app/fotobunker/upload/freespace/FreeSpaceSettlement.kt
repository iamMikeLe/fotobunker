package app.fotobunker.upload.freespace

import app.fotobunker.upload.UploadDao
import app.fotobunker.upload.UploadItem

/** Asks the media library whether a file is still there. A trashed file counts as gone. */
fun interface PhonePresence {
    fun isOnPhone(uri: String): Boolean
}

/** What a removal achieved: [removed] files and their [bytes] are gone; [kept] files are still on the phone. */
data class FreedSpace(
    val removed: Int,
    val bytes: Long,
    val kept: Int,
)

/**
 * Counts only what is confirmed gone. After the system prompt closes, each offered file is looked up again:
 * the ones that are gone are marked in the queue and add their size, the ones still there stay as they were.
 * So a cancelled prompt, or a file the system refused, never shows up as freed space.
 */
class FreeSpaceSettlement(
    private val dao: UploadDao,
    private val presence: PhonePresence,
) {
    suspend fun settle(offered: List<UploadItem>): FreedSpace {
        val (kept, gone) = offered.partition { presence.isOnPhone(it.sourceUri) }
        gone.forEach { dao.markPhoneCopyRemoved(it.id) }
        return FreedSpace(removed = gone.size, bytes = gone.sumOf { it.originalBytes }, kept = kept.size)
    }
}
