package app.fotobunker.upload

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PickedOriginalChooserTest {
    private val picked = PickedFile(displayName = "IMG_1.jpg", bytes = 1_000, mime = "image/jpeg", takenAtMillis = null)

    private fun row(
        id: Int,
        name: String = "IMG_1.jpg",
        bytes: Long = 1_000,
        mime: String? = "image/jpeg",
        takenAtMillis: Long? = null,
    ) = MediaStoreFile("content://media/external/images/media/$id", name, bytes, mime, takenAtMillis)

    @Test
    fun `exactly one matching row is the original`() {
        val chosen = PickedOriginalChooser.choose(picked, canReadOriginals = true) { listOf(row(7), row(8, name = "other.jpg")) }

        assertEquals("content://media/external/images/media/7", chosen?.uri)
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
        assertNull(PickedOriginalChooser.choose(picked, canReadOriginals = true) { emptyList() })
        assertNull(PickedOriginalChooser.choose(picked, canReadOriginals = true) { listOf(row(7, bytes = 999)) })
    }

    @Test
    fun `two matching rows are ambiguous so the picked copy is kept`() {
        assertNull(PickedOriginalChooser.choose(picked, canReadOriginals = true) { listOf(row(7), row(8)) })
    }

    @Test
    fun `the time taken tells two files with the same name and size apart when both are known`() {
        val withTime = picked.copy(takenAtMillis = 5_000)

        val chosen =
            PickedOriginalChooser.choose(withTime, canReadOriginals = true) {
                listOf(row(7, takenAtMillis = 1_000), row(8, takenAtMillis = 5_000))
            }

        assertEquals("content://media/external/images/media/8", chosen?.uri)
    }

    @Test
    fun `a different type does not match`() {
        assertNull(PickedOriginalChooser.choose(picked, canReadOriginals = true) { listOf(row(7, mime = "video/mp4")) })
    }
}
