package app.fotobunker.upload

import java.io.IOException
import java.io.InputStream

/**
 * Tells whether two files hold the same bytes by comparing a block in the middle and one three quarters in (a file
 * shorter than two blocks is compared whole, from its first byte). The
 * photo picker's copy differs from the original only in metadata, which sits at the start of a file, so these blocks
 * are equal for the true original and differ for a different file that merely has the same size. Any read failure
 * counts as a difference.
 */
object SampledBlocks {
    const val BLOCK_BYTES = 64 * 1024

    fun match(
        first: ByteSource,
        second: ByteSource,
    ): Boolean {
        if (first.length != second.length) return false
        return try {
            val offsets = if (first.length < 2 * BLOCK_BYTES) listOf(0L) else listOf(first.length / 2, first.length / 4 * 3)
            offsets.all { offset ->
                val size = minOf(if (first.length < 2 * BLOCK_BYTES) first.length else BLOCK_BYTES.toLong(), first.length - offset).toInt()
                size <= 0 || read(first, offset, size).contentEquals(read(second, offset, size))
            }
        } catch (error: IOException) {
            false
        } catch (error: SecurityException) {
            false
        } catch (error: SourceUnavailableException) {
            false
        }
    }

    private fun read(
        source: ByteSource,
        offset: Long,
        size: Int,
    ): ByteArray = source.open(offset).use { stream -> stream.readExactly(size) }

    private fun InputStream.readExactly(size: Int): ByteArray {
        val buffer = ByteArray(size)
        var done = 0
        while (done < size) {
            val count = read(buffer, done, size - done)
            if (count < 0) throw IOException("The file is shorter than its length")
            done += count
        }
        return buffer
    }
}
