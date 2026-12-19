package app.fotobunker.optimise

import app.fotobunker.upload.ByteSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

class CacheCopyTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun sourceOf(open: () -> InputStream) =
        object : ByteSource {
            override val length = 0L

            override fun open(offset: Long): InputStream = open()
        }

    private class FullDisk : OutputStream() {
        override fun write(byte: Int) = throw IOException("No space left on device")
    }

    @Test
    fun `the bytes are copied and true is returned`() =
        runTest {
            val bytes = ByteArray(200_000) { it.toByte() }
            val target = folder.newFile("copy")

            assertTrue(copyToCache(sourceOf { ByteArrayInputStream(bytes) }, target))

            assertArrayEquals(bytes, target.readBytes())
        }

    @Test
    fun `a full disk gives false and leaves no file`() =
        runTest {
            val target = folder.newFile("copy")

            val copied = copyToCache(sourceOf { ByteArrayInputStream(ByteArray(10)) }, target) { FullDisk() }

            assertFalse(copied)
            assertFalse(target.exists())
        }

    @Test
    fun `a close that fails counts as a failed write and leaves no file`() =
        runTest {
            val target = folder.newFile("copy")
            val failingClose =
                object : OutputStream() {
                    override fun write(byte: Int) = Unit

                    override fun close() = throw IOException("No space left on device")
                }

            val copied = copyToCache(sourceOf { ByteArrayInputStream(ByteArray(10)) }, target) { failingClose }

            assertFalse(copied)
            assertFalse(target.exists())
        }

    @Test
    fun `a target that cannot be opened gives false`() =
        runTest {
            val target = folder.newFolder("missing").resolve("deeper/copy")

            assertFalse(copyToCache(sourceOf { ByteArrayInputStream(ByteArray(10)) }, target))
        }

    @Test
    fun `an original that cannot be read still throws and leaves no file`() =
        runTest {
            val target = folder.newFile("copy")
            val unreadable =
                object : InputStream() {
                    override fun read(): Int = throw IOException("The file cannot be read")
                }

            val error = runCatching { copyToCache(sourceOf { unreadable }, target) }.exceptionOrNull()

            assertTrue(error is IOException)
            assertFalse(target.exists())
        }

    @Test
    fun `cancelling stops the copy and leaves no file`() =
        runTest {
            val target = folder.newFile("copy")
            var job: Job? = null
            var reads = 0
            val cancelling =
                object : InputStream() {
                    override fun read(): Int = throw UnsupportedOperationException()

                    override fun read(
                        buffer: ByteArray,
                        offset: Int,
                        length: Int,
                    ): Int {
                        job?.cancel()
                        // Ends after a few reads, so a copy that ignores the cancel finishes (and fails the test) instead of hanging.
                        return if (++reads > MAX_READS) -1 else length
                    }
                }
            val launched = launch { copyToCache(sourceOf { cancelling }, target) }
            job = launched

            launched.join()

            assertTrue(launched.isCancelled)
            assertFalse(target.exists())
        }

    private companion object {
        const val MAX_READS = 5
    }
}
