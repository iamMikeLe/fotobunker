package app.fotobunker.upload

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class UploadMetadataTest {
    private fun item(
        sha256: String?,
        uploadSha256: String?,
        width: Int = 4000,
        height: Int = 3000,
        durationMillis: Long? = null,
    ) = UploadItem(
        sourceUri = "content://a",
        displayName = "a.jpg",
        kind = MediaKind.PHOTO,
        mime = "image/webp",
        originalBytes = 100,
        sha256 = sha256,
        uploadSha256 = uploadSha256,
        takenAtMillis = 1_718_447_400_000,
        width = width,
        height = height,
        durationMillis = durationMillis,
    )

    @Test
    fun `a smaller copy sends the checksum of the original next to its own`() {
        val metadata = uploadMetadata(item(sha256 = "aa", uploadSha256 = "bb"))

        assertEquals("bb", metadata["sha256"])
        assertEquals("aa", metadata["original_sha256"])
    }

    @Test
    fun `an unchanged file sends no original checksum`() {
        val metadata = uploadMetadata(item(sha256 = "aa", uploadSha256 = "aa"))

        assertEquals("aa", metadata["sha256"])
        assertFalse(metadata.containsKey("original_sha256"))
    }

    @Test
    fun `the preset is sent when the file was optimised with one`() {
        assertEquals("balanced", uploadMetadata(item("aa", "bb"), preset = "balanced")["preset"])
        assertFalse(uploadMetadata(item("aa", "bb")).containsKey("preset"))
    }

    @Test
    fun `a duration the server would refuse is left out`() {
        for (duration in listOf(-1L, 2_147_483_648L)) {
            assertFalse(uploadMetadata(item("aa", "bb", durationMillis = duration)).containsKey("duration_ms"))
        }
        assertEquals("2147483647", uploadMetadata(item("aa", "bb", durationMillis = 2_147_483_647L))["duration_ms"])
        assertEquals("0", uploadMetadata(item("aa", "bb", durationMillis = 0L))["duration_ms"])
    }

    @Test
    fun `a width or height below one is sent as one, because the server needs both`() {
        val metadata = uploadMetadata(item("aa", "bb", width = 0, height = -5))

        assertEquals("1", metadata["width"])
        assertEquals("1", metadata["height"])
        assertEquals("4000", uploadMetadata(item("aa", "bb"))["width"])
    }
}
