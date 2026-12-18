package app.fotobunker.upload

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TusErrorsTest {
    @Test
    fun `the server's error code is kept and a mismatch means the file changed`() {
        val refused = failureFor(422, """{"code":"checksum_mismatch","message":"no match"}""") as UploadRefused

        assertEquals("checksum_mismatch", refused.code)
        assertTrue(refused.isChangedFile)
    }

    @Test
    fun `other refusals are not a changed file`() {
        val refused = failureFor(422, """{"code":"unsupported_file","message":"no"}""") as UploadRefused

        assertFalse(refused.isChangedFile)
    }
}
