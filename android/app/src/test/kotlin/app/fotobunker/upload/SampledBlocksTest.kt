package app.fotobunker.upload

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream

class SampledBlocksTest {
    private fun source(
        bytes: ByteArray,
        fail: Boolean = false,
    ) = object : ByteSource {
        override val length = bytes.size.toLong()

        override fun open(offset: Long): InputStream {
            if (fail) throw IOException("cannot read")
            return ByteArrayInputStream(bytes, offset.toInt(), bytes.size - offset.toInt())
        }
    }

    private fun file(size: Int) = ByteArray(size) { (it * 31 + it / 7).toByte() }

    @Test
    fun `files that differ only at the start match`() {
        val original = file(300_000)
        val copy = original.copyOf().also { for (i in 0 until 1_000) it[i] = 0 }

        assertEquals(true, SampledBlocks.match(source(original), source(copy)))
    }

    @Test
    fun `a different byte in either sampled block does not match`() {
        val original = file(300_000)

        for (position in listOf(150_000, 150_000 + 65_535, 225_000, 225_000 + 65_535)) {
            val changed = original.copyOf().also { it[position] = (it[position] + 1).toByte() }
            assertEquals("byte $position", false, SampledBlocks.match(source(original), source(changed)))
        }
    }

    @Test
    fun `different lengths and unreadable files do not match`() {
        val original = file(100_000)

        assertEquals(false, SampledBlocks.match(source(original), source(file(100_001))))
        assertEquals(false, SampledBlocks.match(source(original), source(original, fail = true)))
    }

    @Test
    fun `a file smaller than a block is compared whole from the middle`() {
        val original = file(1_000)

        assertEquals(true, SampledBlocks.match(source(original), source(original.copyOf())))
        assertEquals(false, SampledBlocks.match(source(original), source(original.copyOf().also { it[999] = 1 })))
    }
}
