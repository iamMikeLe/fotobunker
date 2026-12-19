package app.fotobunker.optimise

import app.fotobunker.upload.ByteSource
import kotlinx.coroutines.CoroutineStart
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
            lateinit var job: Job
            val cancelling =
                object : InputStream() {
                    override fun read(): Int = throw UnsupportedOperationException()

                    override fun read(
                        buffer: ByteArray,
                        offset: Int,
                        length: Int,
                    ): Int {
                        job.cancel()
                        return length
                    }
                }
            job = launch(start = CoroutineStart.UNDISPATCHED) { copyToCache(sourceOf { cancelling }, target) }

            job.join()

            assertTrue(job.isCancelled)
            assertFalse(target.exists())
        }
}
