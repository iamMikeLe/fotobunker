package app.fotobunker.upload

import kotlinx.coroutines.flow.Flow

/** A file to queue, with what is already known about it. */
data class QueuedCandidate(
    val uri: String,
    val description: MediaDescription,
)

/** What the screen and the camera-folder scan do with the queue; the worker reads it through [UploadDao]. */
class UploadQueue(
    private val dao: UploadDao,
    private val media: MediaAccess,
    private val now: () -> Long = System::currentTimeMillis,
) {
    val items: Flow<List<UploadItem>> = dao.observeAll()

    /** Queues picked files; ones that cannot be read are skipped. Returns how many were new. */
    suspend fun enqueue(uris: List<String>): Int =
        enqueueDescribed(
            uris.mapNotNull { uri ->
                try {
                    media.keepAccess(uri)
                    QueuedCandidate(uri, media.describe(uri))
                } catch (error: SourceUnavailableException) {
                    null
                }
            },
        )

    suspend fun enqueueDescribed(candidates: List<QueuedCandidate>): Int =
        candidates.count { (uri, description) ->
            val kind = if (description.mime.startsWith("video/")) MediaKind.VIDEO else MediaKind.PHOTO
            dao.insert(
                UploadItem(
                    sourceUri = uri,
                    displayName = description.displayName,
                    kind = kind,
                    mime = description.mime,
                    originalBytes = description.bytes,
                    createdAtMillis = now(),
                ),
            ) != -1L
        }

    suspend fun retry(item: UploadItem) {
        if (item.status == UploadStatus.FAILED) dao.update(item.retry())
    }

    suspend fun retryAllFailed() = dao.retryAllFailed()

    suspend fun clearFinished() = dao.clearFinished()
}
