package app.fotobunker.upload

import org.junit.Assert.assertEquals
import org.junit.Test

class BackupBookmarkTest {
    private fun rows(vararg ids: Pair<Long, Boolean>) = ids.map { ScannedRow(it.first, it.second) }

    @Test
    fun `the bookmark moves to the newest finished file`() {
        assertEquals(12L, BackupBookmark.next(5, rows(10L to false, 12L to false)))
    }

    @Test
    fun `a pending file holds the bookmark below it so it is found when it finishes`() {
        val scanned = rows(10L to false, 11L to true, 12L to false)
        assertEquals(10L, BackupBookmark.next(5, scanned))
        assertEquals(listOf(10L, 12L), BackupBookmark.toQueue(scanned).map { it.id })
    }

    @Test
    fun `the bookmark never moves back and an empty scan keeps it`() {
        assertEquals(20L, BackupBookmark.next(20, rows(10L to false, 11L to true)))
        assertEquals(20L, BackupBookmark.next(20, emptyList()))
        assertEquals(20L, BackupBookmark.next(20, rows(21L to true)))
    }

    @Test
    fun `a new MediaStore version starts the scan again`() {
        assertEquals(0L, BackupBookmark.forVersion("v1", "v2", 500))
        assertEquals(0L, BackupBookmark.forVersion(null, "v2", 500))
        assertEquals(500L, BackupBookmark.forVersion("v2", "v2", 500))
    }
}
