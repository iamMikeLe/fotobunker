package app.fotobunker.upload

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class UploadMetadataTest {
    private fun item(
        sha256: String?,
        uploadSha256: String?,
    ) = UploadItem(
        sourceUri = "content://a",
        displayName = "a.jpg",
        kind = MediaKind.PHOTO,
        mime = "image/webp",
        originalBytes = 100,
        sha256 = sha256,
        uploadSha256 = uploadSha256,
        takenAtMillis = 1_718_447_400_000,
        width = 4000,
        height = 3000,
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
}
