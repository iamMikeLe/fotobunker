package app.fotobunker.upload

/** One row the camera-folder scan saw. A row is pending while the camera is still writing the file. */
data class ScannedRow(
    val id: Long,
    val isPending: Boolean,
    /** When the row was last changed, in seconds since 1970. */
    val modifiedSeconds: Long = 0,
)

/** The rules for the scan's bookmark, the highest `MediaStore` id that is safe to skip next time. */
object BackupBookmark {
    private const val STALE_PENDING_SECONDS = 24 * 60 * 60L

    /** Only finished files are queued; a pending one is picked up by a later scan, when it is complete. */
    fun toQueue(rows: List<ScannedRow>): List<ScannedRow> = rows.filterNot { it.isPending }

    /**
     * The bookmark after a scan: the newest finished id, but never at or above the lowest pending one, so a
     * file that finishes later (with a lower id than newer, finished files) is still found.
     */
    fun next(
        previous: Long,
        rows: List<ScannedRow>,
        nowSeconds: Long = 0,
    ): Long {
        val newestFinished = rows.filterNot { it.isPending }.maxOfOrNull { it.id } ?: return previous
        // A file left pending for a day is abandoned (a crashed camera app): it must not hold the bookmark for good.
        val lowestPending = rows.filter { it.isPending && nowSeconds - it.modifiedSeconds < STALE_PENDING_SECONDS }.minOfOrNull { it.id }
        val limit = if (lowestPending == null) newestFinished else minOf(newestFinished, lowestPending - 1)
        return maxOf(previous, limit)
    }

    /** `MediaStore` may renumber its ids when its version changes, so the old bookmark means nothing then. */
    fun forVersion(
        storedVersion: String?,
        currentVersion: String,
        storedBookmark: Long,
    ): Long = if (storedVersion == currentVersion) storedBookmark else 0L
}
