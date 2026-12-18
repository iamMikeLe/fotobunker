package app.fotobunker.upload

/** One row the camera-folder scan saw. A row is pending while the camera is still writing the file. */
data class ScannedRow(
    val id: Long,
    val isPending: Boolean,
)

/** The rules for the scan's bookmark, the highest `MediaStore` id that is safe to skip next time. */
object BackupBookmark {
    /** Only finished files are queued; a pending one is picked up by a later scan, when it is complete. */
    fun toQueue(rows: List<ScannedRow>): List<ScannedRow> = rows.filterNot { it.isPending }

    /**
     * The bookmark after a scan: the newest finished id, but never at or above the lowest pending one, so a
     * file that finishes later (with a lower id than newer, finished files) is still found.
     */
    fun next(
        previous: Long,
        rows: List<ScannedRow>,
    ): Long {
        val newestFinished = rows.filterNot { it.isPending }.maxOfOrNull { it.id } ?: return previous
        val lowestPending = rows.filter { it.isPending }.minOfOrNull { it.id }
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
