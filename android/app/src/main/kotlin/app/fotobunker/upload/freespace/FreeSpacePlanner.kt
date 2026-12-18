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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.coroutineContext

sealed interface FreeSpaceCheck {
    /** These items are on the server and unchanged on the phone; [skipped] ones failed a check and stay. */
    data class Ready(
        val items: List<UploadItem>,
        val skipped: Int,
    ) : FreeSpaceCheck {
        val bytes: Long get() = items.sumOf { it.originalBytes }
    }

    data class NothingToFree(
        val skipped: Int,
    ) : FreeSpaceCheck

    /** The server could not confirm anything, so nothing is offered. */
    data object ServerUnavailable : FreeSpaceCheck
}

/**
 * Decides what may be removed from the phone, right before it is offered. An item passes only when
 *  1. the file on the phone still has the size it had when it was hashed (a cheap check that catches most edits),
 *  2. the server, asked now, still has the file (a trashed or deleted item does not count), and
 *  3. the file is read again and its SHA-256 equals the one that was uploaded. Only a hash proves the bytes
 *     are the same; the date modified can stay the same after an edit. The hash is last because it is the slow
 *     step: a phone reads a gigabyte in a few seconds, and the person sees the progress.
 * When the server cannot be asked the answer is [FreeSpaceCheck.ServerUnavailable], never a guess.
 */
class FreeSpacePlanner(
    private val dao: UploadDao,
    private val media: MediaAccess,
    private val lookup: MediaLookup,
) {
    suspend fun check(onProgress: (checked: Int, total: Int) -> Unit = { _, _ -> }): FreeSpaceCheck {
        val candidates = dao.freeable().filter { it.isFreeable() }
        val passed = mutableListOf<UploadItem>()
        candidates.forEachIndexed { index, item ->
            coroutineContext.ensureActive()
            val verdict = verdict(item) ?: return FreeSpaceCheck.ServerUnavailable
            if (verdict) passed += item
            onProgress(index + 1, candidates.size)
        }
        val skipped = candidates.size - passed.size
        return if (passed.isEmpty()) FreeSpaceCheck.NothingToFree(skipped) else FreeSpaceCheck.Ready(passed, skipped)
    }

    /** True to offer the item, false to leave it, null when the server could not be reached. */
    private suspend fun verdict(item: UploadItem): Boolean? {
        val sha256 = item.sha256 ?: return false
        try {
            if (sizeOnPhone(item) != item.originalBytes) return false
            if (lookup.existingMediaId(sha256) == null) return false
        } catch (error: UploadUnavailable) {
            return null
        } catch (error: UploadRefused) {
            return null
        } catch (error: SourceUnavailableException) {
            return false
        }
        return sameBytes(item, sha256)
    }

    private fun sizeOnPhone(item: UploadItem): Long = media.open(item.sourceUri).length

    private suspend fun sameBytes(
        item: UploadItem,
        sha256: String,
    ): Boolean =
        withContext(Dispatchers.IO) {
            try {
                media.open(item.sourceUri).open(0).use { Sha256Hasher.hex(it) } == sha256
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
