package app.fotobunker.library

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.generated.api.MediaApi
import app.fotobunker.api.generated.api.StorageApi
import app.fotobunker.api.generated.model.MediaItem
import app.fotobunker.api.generated.model.MoveToTrashRequest
import app.fotobunker.session.SessionStore
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.time.Instant
import java.util.UUID

data class TimelinePage(
    val items: List<TimelineItem>,
    val nextCursor: String?,
)

/** Space used and saved on the server, and the quota when the admin set one. */
data class StorageSummary(
    val usedBytes: Long,
    val savedBytes: Long,
    val quotaBytes: Long?,
)

/** Raised when the server answers a library request with an error status. */
class LibraryRequestException(
    val statusCode: Int,
) : IOException("The server answered $statusCode")

/** The ids the server moved to the trash, and those it did not (a part failed, so it and the parts after it). */
data class TrashOutcome(
    val moved: List<String>,
    val notMoved: List<String>,
)

/** The most ids one trash request carries; the server refuses more. */
const val TRASH_BATCH_SIZE = 500

/** Reads the signed-in person's timeline and storage from the server. */
class TimelineRepository(
    private val factory: ApiClientFactory,
    private val store: SessionStore,
) {
    suspend fun serverAddress(): String = store.current()?.serverUrl?.trimEnd('/') ?: throw IOException("Signed out")

    suspend fun page(
        cursor: String?,
        limit: Int,
    ): TimelinePage {
        val reply = factory.create(serverAddress(), MediaApi::class.java).listMedia(cursor, limit)
        val body = reply.body()
        if (!reply.isSuccessful || body == null) throw LibraryRequestException(reply.code())
        return TimelinePage(body.items.map(MediaItem::toTimelineItem), body.nextCursor)
    }

    /** Moves the items to the trash in parts of [TRASH_BATCH_SIZE], stopping at the first part that fails. */
    suspend fun moveToTrash(ids: List<String>): TrashOutcome {
        val moved = mutableListOf<String>()
        for (part in ids.chunked(TRASH_BATCH_SIZE)) {
            try {
                val api = factory.create(serverAddress(), MediaApi::class.java)
                val reply = api.moveMediaToTrash(MoveToTrashRequest(part.map(UUID::fromString)))
                if (!reply.isSuccessful) throw LibraryRequestException(reply.code())
            } catch (_: IOException) {
                return TrashOutcome(moved, ids.drop(moved.size))
            } catch (_: SerializationException) {
                return TrashOutcome(moved, ids.drop(moved.size))
            }
            moved += part
        }
        return TrashOutcome(moved, emptyList())
    }

    suspend fun storage(): StorageSummary {
        // A reply that is not Fotobunker JSON (a sign-in page, say) is the same to the person as an unreachable server.
        val reply =
            try {
                factory.create(serverAddress(), StorageApi::class.java).getMyStorage()
            } catch (error: SerializationException) {
                throw IOException("The server answered with something unexpected", error)
            }
        val body = reply.body()
        if (!reply.isSuccessful || body == null) throw LibraryRequestException(reply.code())
        return StorageSummary(body.usedBytes, body.savedBytes, body.quotaBytes)
    }
}

/** What the grid shows of a media item; the album routes return the same items as the timeline. */
fun MediaItem.toTimelineItem() =
    TimelineItem(
        id = id.toString(),
        isVideo = kind == MediaItem.Kind.VIDEO,
        takenAt = Instant.from(takenAt),
        timezone = timezone,
        durationMillis = durationMs?.toLong(),
        width = width,
        height = height,
        bytes = bytes,
        originalBytes = originalBytes,
        preset = preset?.value,
        hdr = hdr,
    )
