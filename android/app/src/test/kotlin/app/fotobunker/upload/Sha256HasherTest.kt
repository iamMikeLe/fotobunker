package app.fotobunker.upload

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

class Sha256HasherTest {
    @Test
    fun `hashes the known test vector as lowercase hex`() {
        val hex = Sha256Hasher.hex(ByteArrayInputStream("abc".toByteArray()))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hex)
    }

    @Test
    fun `reads a stream larger than its buffer in pieces`() {
        var largestRead = 0
        val stream =
            object : InputStream() {
                private var remaining = 5_000_000L

                override fun read(): Int = if (remaining-- > 0) 0 else -1

                override fun read(
                    buffer: ByteArray,
                    offset: Int,
                    length: Int,
                ): Int {
                    if (remaining <= 0) return -1
                    val count = minOf(length.toLong(), remaining).toInt()
                    remaining -= count
                    largestRead = maxOf(largestRead, count)
                    return count
                }
            }
        val hex = Sha256Hasher.hex(stream)
        assertEquals(64, hex.length)
        assertEquals(true, largestRead <= 1 shl 20)
    }
}
