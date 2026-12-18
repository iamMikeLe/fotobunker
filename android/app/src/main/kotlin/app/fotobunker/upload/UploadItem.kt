package app.fotobunker.upload

import androidx.room.ColumnInfo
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
    /** The server said the bytes did not match once and the file was hashed again; a second time is final. */
    val rehashed: Boolean = false,
    /** The phone's copy was deleted or trashed after the server confirmed it, so it is not offered again. */
    @ColumnInfo(defaultValue = "0") val phoneCopyRemoved: Boolean = false,
    /**
     * The phone's copy was moved to the phone's trash. Kept apart from [phoneCopyRemoved] because the file is not
     * gone: it can be restored, and a restored file is then never offered again (the safe side of the two).
     */
    @ColumnInfo(defaultValue = "0") val phoneCopyTrashed: Boolean = false,
) {
    /** The item moved to [next]; throws when the state machine does not allow it. */
    fun moveTo(next: UploadStatus): UploadItem {
        check(status.canMoveTo(next)) { "An item cannot go from $status to $next" }
        return copy(status = next, progress = 0f)
    }

    /** A failed item, queued again from the start of its steps; the file is hashed again, as it may have changed. */
    fun retry(): UploadItem = moveTo(UploadStatus.QUEUED).copy(attempts = 0, failure = null, rehashed = false).withoutHash()

    /** Forgets the checksums, the optimised size and the upload address, so the next run starts from the file. */
    fun withoutHash(): UploadItem = copy(sha256 = null, uploadSha256 = null, optimisedBytes = null, uploadUrl = null)
}
