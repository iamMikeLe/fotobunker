package app.fotobunker.upload

import app.fotobunker.session.SessionStore
import app.fotobunker.session.account
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/** A file to queue, with what is already known about it. */
data class QueuedCandidate(
    val uri: String,
    val description: MediaDescription,
)

/** What the screen and the camera-folder scan do with the queue; the worker reads it through [UploadDao]. */
class UploadQueue(
    private val dao: UploadDao,
    private val media: MediaAccess,
    private val sessions: SessionStore,
    private val queueLock: UploadQueueLock,
    private val now: () -> Long = System::currentTimeMillis,
) {
    val items: Flow<List<UploadItem>> = dao.observeVisible(VISIBLE_FINISHED)
    val finishedCount: Flow<Int> = dao.observeFinishedCount()
    val totalCount: Flow<Int> = dao.observeTotalCount()

    /** Queues picked files; ones that cannot be read are skipped. Returns how many were new. */
    suspend fun enqueue(uris: List<String>): Int {
        val account = sessions.current()?.account ?: return 0
        val candidates = describePicked(uris)
        // The files are read without the lock (slow); they are queued only if the account is still the one they were picked for.
        return queueLock.hold { if (sessions.current()?.account == account) enqueueDescribed(candidates) else 0 }
    }

    // Looking up the original queries the media library and reads file blocks, so it stays off the main thread.
    private suspend fun describePicked(uris: List<String>): List<QueuedCandidate> =
        withContext(Dispatchers.IO) {
            uris.mapNotNull { picked ->
                try {
                    media.keepAccess(picked)
                    // The original, when it is found, is queued under its own address: it is read with its
                    // location, has its real name, and is the same item auto-backup queues for the camera copy.
                    val uri = media.resolvePicked(picked)
                    QueuedCandidate(uri, media.describe(uri))
                } catch (error: SourceUnavailableException) {
                    null
                }
            }
        }

    suspend fun enqueueDescribed(candidates: List<QueuedCandidate>): Int {
        val created = now()
        val items =
            candidates.map { (uri, description) ->
                UploadItem(
                    sourceUri = uri,
                    displayName = description.displayName,
                    kind = if (description.mime.startsWith("video/")) MediaKind.VIDEO else MediaKind.PHOTO,
                    mime = description.mime,
                    originalBytes = description.bytes,
                    createdAtMillis = created,
                )
            }
        return dao.insertAll(items).count { it != -1L }
    }

    suspend fun retry(item: UploadItem) {
        if (item.status == UploadStatus.FAILED) dao.update(item.retry())
    }

    suspend fun retryAllFailed() = dao.retryAllFailed()

    suspend fun clearFinished() = dao.clearFinished()

    private companion object {
        /** The screen lists every unfinished item but only the newest finished ones, so a camera roll stays light. */
        const val VISIBLE_FINISHED = 50
    }
}
