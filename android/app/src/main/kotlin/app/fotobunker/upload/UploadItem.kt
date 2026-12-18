package app.fotobunker.upload

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class MediaKind { PHOTO, VIDEO }

/** Why an item failed, kept as a code so the screen can say it in the person's language. */
enum class FailureReason {
    TOO_LARGE,
    UNSUPPORTED,
    REJECTED,
    SOURCE_UNAVAILABLE,
    TOO_MANY_RETRIES,
}

/** One photo or video in the upload queue. [sourceUri] is unique, so a file is queued once. */
@Entity(tableName = "upload_item", indices = [Index(value = ["sourceUri"], unique = true)])
data class UploadItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceUri: String,
    val displayName: String,
    val kind: MediaKind,
    val mime: String,
    val originalBytes: Long,
    val status: UploadStatus = UploadStatus.QUEUED,
    /** Progress of the current step, 0 to 1. */
    val progress: Float = 0f,
    val attempts: Int = 0,
    val failure: FailureReason? = null,
    /** SHA-256 of the original, which the server is asked about. */
    val sha256: String? = null,
    /** SHA-256 of the bytes that are uploaded; the same as [sha256] when the file is not changed. */
    val uploadSha256: String? = null,
    /** Size after the optimise step; null before it ran. */
    val optimisedBytes: Long? = null,
    /** Where the tus upload lives on the server, kept so it resumes after a restart. */
    val uploadUrl: String? = null,
    val mediaId: String? = null,
    val takenAtMillis: Long? = null,
    val timezone: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val durationMillis: Long? = null,
    val hdr: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val createdAtMillis: Long = 0,
) {
    /** The item moved to [next]; throws when the state machine does not allow it. */
    fun moveTo(next: UploadStatus): UploadItem {
        check(status.canMoveTo(next)) { "An item cannot go from $status to $next" }
        return copy(status = next, progress = 0f)
    }

    /** A failed item, queued again from the start of its steps. */
    fun retry(): UploadItem = moveTo(UploadStatus.QUEUED).copy(attempts = 0, failure = null)
}
