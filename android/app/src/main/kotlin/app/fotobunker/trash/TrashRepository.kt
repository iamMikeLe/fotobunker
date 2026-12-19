package app.fotobunker.trash

import app.fotobunker.api.ApiClientFactory
import app.fotobunker.api.generated.api.MediaApi
import app.fotobunker.api.generated.model.MediaItem
import app.fotobunker.library.LibraryRequestException
import app.fotobunker.library.TimelineItem
import app.fotobunker.session.SessionStore
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.math.ceil

/** How long the server keeps a deleted item before it is removed for good. */
private const val TRASH_RETENTION_DAYS = 30L
private const val SECONDS_PER_DAY = 86_400.0

data class TrashItem(
    val item: TimelineItem,
    val deletedAt: Instant,
)

data class TrashPage(
    val items: List<TrashItem>,
    val nextCursor: String?,
)

/** Whole days until the server removes an item deleted at [deletedAt]; a part of a day counts as a day. */
fun daysLeftInTrash(
    deletedAt: Instant,
    now: Instant,
): Int {
    val remaining = Duration.between(now, deletedAt.plus(Duration.ofDays(TRASH_RETENTION_DAYS))).seconds
    return ceil(remaining / SECONDS_PER_DAY).toInt().coerceAtLeast(0)
}

/** Reads the signed-in person's trash from the server and brings items back from it. */
class TrashRepository(
    private val factory: ApiClientFactory,
    private val store: SessionStore,
) {
    suspend fun serverAddress(): String = store.current()?.serverUrl?.trimEnd('/') ?: throw IOException("Signed out")

    suspend fun page(
        cursor: String?,
        limit: Int,
    ): TrashPage {
        val reply = factory.create(serverAddress(), MediaApi::class.java).listTrash(cursor, limit)
        val body = reply.body()
        if (!reply.isSuccessful || body == null) throw LibraryRequestException(reply.code())
        return TrashPage(body.items.mapNotNull(::toTrashItem), body.nextCursor)
    }

    suspend fun restore(id: String) {
        // A reply that is not Fotobunker JSON (a sign-in page, say) is the same to the person as an unreachable server.
        val reply =
            try {
                factory.create(serverAddress(), MediaApi::class.java).restoreMedia(UUID.fromString(id))
            } catch (error: SerializationException) {
                throw IOException("The server answered with something unexpected", error)
            }
        if (!reply.isSuccessful) throw LibraryRequestException(reply.code())
    }

    // An item without a deletion time is not in the trash; the server never sends one here.
    private fun toTrashItem(item: MediaItem): TrashItem? {
        val deletedAt = item.deletedAt ?: return null
        return TrashItem(
            TimelineItem(
                id = item.id.toString(),
                isVideo = item.kind == MediaItem.Kind.VIDEO,
                takenAt = Instant.from(item.takenAt),
                timezone = item.timezone,
                durationMillis = item.durationMs?.toLong(),
            ),
            Instant.from(deletedAt),
        )
    }
}
