package app.fotobunker.library

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.generated.api.MediaApi
import app.fotobunker.api.generated.api.StorageApi
import app.fotobunker.api.generated.model.MediaItem
import app.fotobunker.session.SessionStore
import java.io.IOException
import java.time.Instant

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

    suspend fun storage(): StorageSummary {
        val reply = factory.create(serverAddress(), StorageApi::class.java).getMyStorage()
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
