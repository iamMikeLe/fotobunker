package app.fotobunker.upload

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PickedOriginalChooserTest {
    // The picker names a copy after an id, so the name is not the original's.
    private val picked = PickedFile("1000000038.jpg", bytes = 1_000, mime = "image/jpeg", width = 4000, height = 3000, takenAtMillis = null)

    private fun row(
        id: Int,
        name: String = "IMG_1.jpg",
        bytes: Long = 1_000,
        mime: String? = "image/jpeg",
        width: Int? = 4000,
        height: Int? = 3000,
        takenAtMillis: Long? = null,
    ) = MediaStoreFile("content://media/external/images/media/$id", name, bytes, mime, width, height, takenAtMillis)

    private fun choose(
        from: PickedFile = picked,
        vararg rows: MediaStoreFile,
    ) = PickedOriginalChooser.fitting(from, rows.toList()).singleOrNull()?.uri

    @Test
    fun `exactly one row with the same size, type and pixels is the original`() {
        assertEquals("content://media/external/images/media/7", choose(rows = arrayOf(row(7), row(8, bytes = 999))))
    }

    @Test
    fun `no match keeps the picked copy`() {
        assertNull(choose(rows = emptyArray()))
        assertNull(choose(rows = arrayOf(row(7, bytes = 999))))
        assertNull(choose(rows = arrayOf(row(7, width = 3000, height = 4000))))
        assertNull(choose(rows = arrayOf(row(7, mime = "video/mp4"))))
    }

    @Test
    fun `two matching rows are two candidates`() {
        assertNull(choose(rows = arrayOf(row(7), row(8))))
    }

    @Test
    fun `the real name tells matching files apart`() {
        val named = picked.copy(displayName = "IMG_1.jpg")

        assertEquals("content://media/external/images/media/8", choose(named, rows = arrayOf(row(7, name = "IMG_2.jpg"), row(8))))
    }

    @Test
    fun `a time taken that contradicts the picked one rules the file out`() {
        val timed = picked.copy(takenAtMillis = 5_000)

        assertNull(choose(timed, rows = arrayOf(row(7, takenAtMillis = 1_000))))
        assertEquals(
            "content://media/external/images/media/8",
            choose(timed, rows = arrayOf(row(7, takenAtMillis = 1_000), row(8, takenAtMillis = 5_000))),
        )
    }

    @Test
    fun `a time taken known on one side only does not rule a file out`() {
        assertEquals("content://media/external/images/media/7", choose(picked.copy(takenAtMillis = 5_000), rows = arrayOf(row(7))))
        assertEquals("content://media/external/images/media/7", choose(picked, rows = arrayOf(row(7, takenAtMillis = 1_000))))
    }

    @Test
    fun `unknown pixel size does not rule a file out`() {
        val document = picked.copy(width = null, height = null)

        assertEquals("content://media/external/images/media/7", choose(document, rows = arrayOf(row(7))))
    }
}
