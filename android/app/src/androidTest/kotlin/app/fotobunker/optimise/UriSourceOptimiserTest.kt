package app.fotobunker.optimise

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import app.fotobunker.optimise.photo.ImagePhotoOptimiser
import app.fotobunker.optimise.video.Media3VideoOptimiser
import app.fotobunker.upload.ByteSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.InputStream

// A source that can only be read through its URI: reading its bytes fails, so an optimiser that copies it first fails too.
class UriSourceOptimiserTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var work: File
    private val balanced = BuiltInPresets.balanced

    @Before
    fun makeFolder() {
        work = File(instrumentation.targetContext.cacheDir, "uri-source-test-${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun removeFolder() {
        work.deleteRecursively()
    }

    private fun sample(name: String): File =
        File(work, name).also { target ->
            instrumentation.context.assets
                .open(name)
                .use { input -> target.outputStream().use { input.copyTo(it) } }
        }

    private fun uriOnly(file: File) =
        object : ByteSource {
            override val length = file.length()
            override val contentUri: String = Uri.fromFile(file).toString()

            override fun open(offset: Long): InputStream = throw AssertionError("The bytes were read instead of the URI")
        }

    private fun cacheCopies() = File(work, "out").listFiles().orEmpty().filter { it.name.startsWith("original-") }

    @Test
    fun photoIsDecodedFromTheUriWithoutACopyInTheCache() {
        val file = sample("photo-sdr.jpg")
        val optimiser = ImagePhotoOptimiser(File(work, "out"), instrumentation.targetContext.contentResolver) { balanced }

        val output = runBlocking { optimiser.optimise(OptimiserInput(uriOnly(file), "image/jpeg")) {} }

        assertFalse(output.isOriginal)
        assertTrue(output.source.length < file.length())
        assertEquals("image/webp", output.mime)
        assertTrue(cacheCopies().isEmpty())
        output.cleanup()
    }

    @Test
    fun videoIsReadFromTheUriWithoutACopyInTheCache() {
        val file = sample("video-4k60-hdr.mp4")
        val optimiser = Media3VideoOptimiser(instrumentation.targetContext, File(work, "out")) { balanced }

        val output = runBlocking { optimiser.optimise(OptimiserInput(uriOnly(file), "video/mp4")) {} }

        // Reading the bytes throws, so reaching a result at all means the video was probed through its URI.
        assertTrue(cacheCopies().isEmpty())
        // A phone with no HEVC encoder uploads the original, so the export itself is checked only where there is one.
        assumeTrue("no HEVC encoder on this device", !output.isOriginal)
        assertTrue(output.source.length < file.length())
        output.cleanup()
    }
}
