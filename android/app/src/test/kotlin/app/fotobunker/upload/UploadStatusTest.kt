package app.fotobunker.upload

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadStatusTest {
    private fun item(status: UploadStatus = UploadStatus.QUEUED) =
        UploadItem(
            sourceUri = "content://media/external/images/media/1",
            displayName = "IMG_1.jpg",
            kind = MediaKind.PHOTO,
            mime = "image/jpeg",
            originalBytes = 1000,
            status = status,
        )

    @Test
    fun `an item goes through the steps in order`() {
        val steps = listOf(UploadStatus.QUEUED, UploadStatus.HASHING, UploadStatus.OPTIMISING, UploadStatus.UPLOADING, UploadStatus.DONE)
        steps.zipWithNext().forEach { (from, to) -> assertTrue("$from -> $to", from.canMoveTo(to)) }
    }

    @Test
    fun `steps cannot be skipped`() {
        assertFalse(UploadStatus.QUEUED.canMoveTo(UploadStatus.UPLOADING))
        assertFalse(UploadStatus.HASHING.canMoveTo(UploadStatus.UPLOADING))
        assertFalse(UploadStatus.OPTIMISING.canMoveTo(UploadStatus.DONE))
    }

    @Test
    fun `a failed item retries from the queue`() {
        assertTrue(UploadStatus.FAILED.canMoveTo(UploadStatus.QUEUED))
        assertFalse(UploadStatus.FAILED.canMoveTo(UploadStatus.UPLOADING))
        val retried = item(UploadStatus.FAILED).copy(attempts = 5, failure = FailureReason.REJECTED, progress = 0.4f).retry()
        assertEquals(UploadStatus.QUEUED, retried.status)
        assertEquals(0, retried.attempts)
        assertNull(retried.failure)
    }

    @Test
    fun `a duplicate skips optimising and uploading and counts as done`() {
        assertEquals(UploadStatus.DUPLICATE, statusAfterCheck(existingMediaId = "6f1c"))
        assertEquals(UploadStatus.OPTIMISING, statusAfterCheck(existingMediaId = null))
        assertTrue(UploadStatus.HASHING.canMoveTo(UploadStatus.DUPLICATE))
        assertTrue(UploadStatus.DUPLICATE.isFinished)
        assertTrue(UploadStatus.DONE.isFinished)
        assertFalse(UploadStatus.FAILED.isFinished)
        UploadStatus.entries.forEach { assertFalse(UploadStatus.DUPLICATE.canMoveTo(it)) }
    }

    @Test
    fun `moving an item to a state it cannot reach is refused`() {
        assertThrows(IllegalStateException::class.java) { item(UploadStatus.DONE).moveTo(UploadStatus.QUEUED) }
        assertEquals(UploadStatus.HASHING, item().moveTo(UploadStatus.HASHING).status)
    }
}
