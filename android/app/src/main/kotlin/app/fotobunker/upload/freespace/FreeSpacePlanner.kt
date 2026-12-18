package app.fotobunker.upload.freespace

import app.fotobunker.upload.MediaAccess
import app.fotobunker.upload.MediaLookup
import app.fotobunker.upload.Sha256Hasher
import app.fotobunker.upload.SourceUnavailableException
import app.fotobunker.upload.UploadDao
import app.fotobunker.upload.UploadItem
import app.fotobunker.upload.UploadRefused
import app.fotobunker.upload.UploadUnavailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException

sealed interface FreeSpaceCheck {
    /**
     * These items are on the server and unchanged on the phone; [skipped] ones failed a check and stay, [redacted] of
     * them because the phone only lets the app read a copy with the location removed. [stamps] are what the
     * files looked like when checked, to compare once more just before they are removed.
     */
    data class Ready(
        val items: List<UploadItem>,
        val skipped: Int,
        val redacted: Int = 0,
        val stamps: Map<Long, FileStamp> = emptyMap(),
    ) : FreeSpaceCheck {
        val bytes: Long get() = items.sumOf { it.originalBytes }
    }

    data class NothingToFree(
        val skipped: Int,
        val redacted: Int = 0,
    ) : FreeSpaceCheck

    /** The server could not confirm anything, so nothing is offered. */
    data object ServerUnavailable : FreeSpaceCheck
}

private enum class Verdict { OFFER, LEAVE, REDACTED, UNCOUNTED, SERVER_DOWN }

/**
 * Decides what may be removed from the phone, right before it is offered. An item passes only when
 *  1. the app reads the original file, not the system's copy with the location removed (that copy is not the
 *     camera's file, so deleting after uploading it would destroy the only copy of the location),
 *  2. the file on the phone still has the size it had when it was hashed (a cheap check that catches most edits),
 *  3. the server, asked now, still has the file (a trashed or deleted item does not count), and
 *  4. the file is read again and its SHA-256 equals the one that was uploaded, and it did not change while being
 *     read. Only a hash proves the bytes are the same; the date modified can stay the same after an edit. The hash
 *     is last because it is the slow step: a phone reads a gigabyte in a few seconds, and the person sees progress.
 * A file that is already gone, or in the phone's trash, is only marked in the queue and is neither offered nor counted;
 * one the app cannot see (partial photo access) is left alone and not marked, as is one whose stamp cannot be read.
 * When the server cannot be asked the answer is [FreeSpaceCheck.ServerUnavailable], never a guess.
 */
class FreeSpacePlanner(
    private val dao: UploadDao,
    private val media: MediaAccess,
    private val presence: PhonePresence = PhonePresence { PhoneFileState.PRESENT },
    private val stamper: FileStamper,
    private val lookup: MediaLookup,
) {
    /** [onProgress] gets the bytes checked so far and the bytes to check in all. */
    suspend fun check(onProgress: (checkedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }): FreeSpaceCheck =
        withContext(Dispatchers.IO) {
            val candidates = dao.freeable().filter { it.isFreeable() }
            val total = candidates.sumOf { it.originalBytes }
            val passed = mutableListOf<UploadItem>()
            val stamps = mutableMapOf<Long, FileStamp>()
            var skipped = 0
            var redacted = 0
            var done = 0L
            for (item in candidates) {
                currentCoroutineContext().ensureActive()
                val base = done
                when (verdict(item, stamps) { onProgress(base + it, total) }) {
                    Verdict.OFFER -> passed += item
                    Verdict.LEAVE -> skipped++
                    Verdict.REDACTED -> {
                        skipped++
                        redacted++
                    }
                    Verdict.UNCOUNTED -> Unit
                    Verdict.SERVER_DOWN -> return@withContext FreeSpaceCheck.ServerUnavailable
                }
                done += item.originalBytes
                onProgress(done, total)
            }
            if (passed.isEmpty()) {
                FreeSpaceCheck.NothingToFree(
                    skipped,
                    redacted,
                )
            } else {
                FreeSpaceCheck.Ready(passed, skipped, redacted, stamps)
            }
        }

    private suspend fun verdict(
        item: UploadItem,
        stamps: MutableMap<Long, FileStamp>,
        onBytes: (Long) -> Unit,
    ): Verdict {
        val sha256 = item.sha256 ?: return Verdict.LEAVE
        when (presence.stateOf(item.sourceUri)) {
            PhoneFileState.GONE -> {
                dao.markPhoneCopyRemoved(item.id)
                return Verdict.UNCOUNTED
            }
            PhoneFileState.TRASHED -> {
                dao.markPhoneCopyTrashed(item.id)
                return Verdict.UNCOUNTED
            }
            PhoneFileState.UNKNOWN -> return Verdict.LEAVE
            PhoneFileState.PRESENT -> Unit
        }
        try {
            if (!media.readsOriginal(item.sourceUri)) return Verdict.REDACTED
            if (media.open(item.sourceUri).length != item.originalBytes) return Verdict.LEAVE
            if (lookup.existingMediaId(sha256) == null) return Verdict.LEAVE
        } catch (error: UploadUnavailable) {
            return Verdict.SERVER_DOWN
        } catch (error: UploadRefused) {
            return Verdict.SERVER_DOWN
        } catch (error: SourceUnavailableException) {
            return Verdict.LEAVE
        }
        val before = stamper.stamp(item.sourceUri) ?: return Verdict.LEAVE
        if (!sameBytes(item, sha256, onBytes) || stamper.stamp(item.sourceUri) != before) return Verdict.LEAVE
        stamps[item.id] = before
        return Verdict.OFFER
    }

    private suspend fun sameBytes(
        item: UploadItem,
        sha256: String,
        onBytes: (Long) -> Unit,
    ): Boolean {
        val context = currentCoroutineContext()
        return try {
            // Checked at every piece, so cancelling the check stops the reading too.
            media.open(item.sourceUri).open(0).use { stream ->
                Sha256Hasher.hex(stream) {
                    context.ensureActive()
                    onBytes(it)
                } == sha256
            }
        } catch (error: SourceUnavailableException) {
            false
        } catch (error: IOException) {
            false
        } catch (error: SecurityException) {
            // Access to the file ended; it is left alone.
            false
        }
    }
}
