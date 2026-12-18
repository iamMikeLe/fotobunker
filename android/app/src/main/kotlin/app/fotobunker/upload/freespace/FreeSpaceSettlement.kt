package app.fotobunker.upload.freespace

import app.fotobunker.upload.UploadDao
import app.fotobunker.upload.UploadItem

/**
 * [UNKNOWN] is an empty answer the app cannot trust: the library also hides rows the app may not see (partial photo
 * access on Android 14, or a permission taken back). It is never taken for [GONE].
 */
enum class PhoneFileState { PRESENT, TRASHED, GONE, UNKNOWN }

/** Asks the media library about a file, trashed ones included. */
fun interface PhonePresence {
    fun stateOf(uri: String): PhoneFileState
}

/** What a file looked like on the phone; a change in any part means the file may have been edited. */
data class FileStamp(
    val size: Long,
    val dateModified: Long,
    /** The media library's change counter (Android 11 and later); 0 before. */
    val generation: Long,
)

/** Reads a file's [FileStamp]; null when the library does not answer. */
fun interface FileStamper {
    fun stamp(uri: String): FileStamp?
}

/** What a removal achieved: [removed] files and their [bytes] are gone (or in the trash); [kept] are still on the phone. */
data class FreedSpace(
    val removed: Int,
    val bytes: Long,
    val kept: Int,
)

/**
 * Counts only what is confirmed gone. After the system prompt closes, each offered file is looked up again:
 * the ones that are gone are marked in the queue and add their size, the ones in the trash are marked as trashed,
 * the ones still there stay as they were. So a cancelled prompt, or a file the system refused, never shows up as
 * freed space.
 */
class FreeSpaceSettlement(
    private val dao: UploadDao,
    private val presence: PhonePresence,
) {
    suspend fun settle(offered: List<UploadItem>): FreedSpace {
        var removed = 0
        var bytes = 0L
        for (item in offered) {
            when (presence.stateOf(item.sourceUri)) {
                PhoneFileState.PRESENT, PhoneFileState.UNKNOWN -> continue
                PhoneFileState.GONE -> dao.markPhoneCopyRemoved(item.id)
                PhoneFileState.TRASHED -> dao.markPhoneCopyTrashed(item.id)
            }
            removed++
            bytes += item.originalBytes
        }
        return FreedSpace(removed = removed, bytes = bytes, kept = offered.size - removed)
    }
}
