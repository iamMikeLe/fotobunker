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
        canReadOriginals: Boolean = true,
        vararg rows: MediaStoreFile,
    ) = PickedOriginalChooser.choose(from, canReadOriginals) { rows.toList() }?.uri

    @Test
    fun `exactly one row with the same size, type and pixels is the original`() {
        assertEquals("content://media/external/images/media/7", choose(rows = arrayOf(row(7), row(8, bytes = 999))))
    }

    @Test
    fun `without full access and location access nothing is looked up`() {
        var asked = false
        val chosen =
            PickedOriginalChooser.choose(picked, canReadOriginals = false) {
                asked = true
                listOf(row(7))
            }

        assertNull(chosen)
        assertEquals(false, asked)
    }

    @Test
    fun `no match keeps the picked copy`() {
        assertNull(choose(rows = emptyArray()))
        assertNull(choose(rows = arrayOf(row(7, bytes = 999))))
        assertNull(choose(rows = arrayOf(row(7, width = 3000, height = 4000))))
        assertNull(choose(rows = arrayOf(row(7, mime = "video/mp4"))))
    }

    @Test
    fun `two matching rows are ambiguous so the picked copy is kept`() {
        assertNull(choose(rows = arrayOf(row(7), row(8))))
    }

    @Test
    fun `the real name then the time taken tell matching files apart`() {
        val named = picked.copy(displayName = "IMG_1.jpg")
        assertEquals("content://media/external/images/media/8", choose(named, rows = arrayOf(row(7, name = "IMG_2.jpg"), row(8))))

        val timed = picked.copy(takenAtMillis = 5_000)
        assertEquals(
            "content://media/external/images/media/8",
            choose(timed, rows = arrayOf(row(7, takenAtMillis = 1_000), row(8, takenAtMillis = 5_000))),
        )
    }

    @Test
    fun `a name or time that fits no row does not rule the file out`() {
        val timed = picked.copy(takenAtMillis = 5_000)

        assertEquals("content://media/external/images/media/7", choose(timed, rows = arrayOf(row(7, takenAtMillis = 1_000))))
    }

    @Test
    fun `unknown pixel size does not rule a file out`() {
        val document = picked.copy(width = null, height = null)

        assertEquals("content://media/external/images/media/7", choose(document, rows = arrayOf(row(7))))
    }
}
