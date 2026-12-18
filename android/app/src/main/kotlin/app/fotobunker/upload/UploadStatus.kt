package app.fotobunker.upload

/**
 * Where an item is in the queue. An item moves forward one step at a time; a [FAILED] item goes back to
 * [QUEUED] when the person retries it, and an item interrupted by a restart or a network drop is queued again.
 */
enum class UploadStatus {
    QUEUED,
    HASHING,
    OPTIMISING,
    UPLOADING,
    DONE,

    /** The server already had the file: nothing was uploaded, and the item counts as done. */
    DUPLICATE,
    FAILED,
    ;

    val isFinished: Boolean get() = this == DONE || this == DUPLICATE

    /** One of the steps that run on the item right now. */
    val isActive: Boolean get() = this == HASHING || this == OPTIMISING || this == UPLOADING

    /** The worker still has something to do with the item. */
    val isWaiting: Boolean get() = this == QUEUED || isActive

    fun canMoveTo(next: UploadStatus): Boolean =
        when (this) {
            QUEUED -> next == HASHING || next == FAILED
            HASHING -> next in setOf(OPTIMISING, DUPLICATE, FAILED, QUEUED)
            OPTIMISING -> next in setOf(UPLOADING, FAILED, QUEUED)
            UPLOADING -> next in setOf(DONE, FAILED, QUEUED)
            FAILED -> next == QUEUED
            DONE, DUPLICATE -> false
        }
}

/** The step after the server was asked about the file: a known file is a duplicate, a new one is optimised. */
fun statusAfterCheck(existingMediaId: String?): UploadStatus =
    if (existingMediaId !=
        null
    ) {
        UploadStatus.DUPLICATE
    } else {
        UploadStatus.OPTIMISING
    }
