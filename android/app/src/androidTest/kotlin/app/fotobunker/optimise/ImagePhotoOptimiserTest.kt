package app.fotobunker.optimise

import android.graphics.Bitmap
import android.graphics.Gainmap
import android.graphics.ImageDecoder
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import app.fotobunker.optimise.photo.ImagePhotoOptimiser
import app.fotobunker.optimise.photo.isMotionPhoto
import app.fotobunker.upload.ByteSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random

// Instrumented tests run on dex, which does not allow spaces in names, so these are camelCase.
class ImagePhotoOptimiserTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var work: File
    private val balanced = BuiltInPresets.balanced

    @Before
    fun makeFolder() {
        work = File(instrumentation.targetContext.cacheDir, "optimiser-test-${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun removeFolder() {
        work.deleteRecursively()
    }

    private fun optimiser(preset: OptimisePreset = balanced) =
        ImagePhotoOptimiser(
            File(work, "out").apply {
                mkdirs()
            },
            contentResolver = null,
        ) { preset }

    private fun sampleCopy(name: String = "photo-sdr.jpg"): File =
        File(work, name).also { target ->
            instrumentation.context.assets
                .open("photo-sdr.jpg")
                .use { input -> target.outputStream().use { input.copyTo(it) } }
        }

    private fun sourceOf(file: File) =
        object : ByteSource {
            override val length = file.length()

            override fun open(offset: Long): InputStream = file.inputStream().also { it.skip(offset) }
        }

    private fun optimise(
        file: File,
        mime: String = "image/jpeg",
        preset: OptimisePreset = balanced,
    ): OptimiserOutput = runBlocking { optimiser(preset).optimise(OptimiserInput(sourceOf(file), mime)) {} }

    private fun dimensions(file: File): Pair<Int, Int> {
        val size = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)).let { it.width to it.height }
        return size
    }

    private fun outputFile(output: OptimiserOutput): File {
        val file = File(work, "result")
        output.source.open(0).use { input -> FileOutputStream(file).use { input.copyTo(it) } }
        return file
    }

    @Test
    fun sampleBecomesSmallerWebpAtThePresetSizeWithItsExif() {
        val original = sampleCopy()

        val output = optimise(original)

        assertFalse(output.isOriginal)
        assertEquals("image/webp", output.mime)
        assertTrue(output.source.length < original.length())
        val result = outputFile(output)
        assertEquals(4000 to 3000, dimensions(result))
        assertEquals(4000, output.width)
        assertEquals(3000, output.height)
        val exif = ExifInterface(result)
        assertEquals("2024:06:15 10:30:00", exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertEquals("Fotobunker Sample", exif.getAttribute(ExifInterface.TAG_MAKE))
        assertEquals("Sample Camera 1", exif.getAttribute(ExifInterface.TAG_MODEL))
        assertNotNull(exif.latLong)
        assertEquals(ExifInterface.ORIENTATION_NORMAL, exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, -1))
        output.cleanup()
    }

    @Test
    fun aRotatedPhotoIsRotatedInThePixelsAndMarkedUpright() {
        val original = sampleCopy()
        ExifInterface(original).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }

        val output = optimise(original)

        val result = outputFile(output)
        assertEquals(3000 to 4000, dimensions(result))
        assertEquals(ExifInterface.ORIENTATION_NORMAL, ExifInterface(result).getAttributeInt(ExifInterface.TAG_ORIENTATION, -1))
        output.cleanup()
    }

    @Test
    fun cleanupDeletesTheFileTheOptimiserMade() {
        val output = optimise(sampleCopy())
        val made = File(work, "out").listFiles().orEmpty()
        assertTrue(made.isNotEmpty())

        output.cleanup()

        assertTrue(File(work, "out").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun anUltraHdrPhotoStaysUltraHdrAndKeepsItsExif() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        val original = ultraHdrPhoto()
        ExifInterface(original).apply {
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2024:06:15 10:30:00")
            saveAttributes()
        }
        assertTrue("the test photo must have its gain map", hasGainmap(original))

        // The photo is 1600 x 1200: a preset of 800 px scales it down, and the gain map has to survive that.
        val output = optimise(original, preset = balanced.copy(photoLongSidePixels = 800))

        assertFalse(output.isOriginal)
        assertEquals("image/jpeg", output.mime)
        assertTrue(output.hdr == true)
        assertEquals(800 to 600, output.width to output.height)
        assertTrue(output.source.length < original.length())
        val result = outputFile(output)
        assertEquals(800 to 600, dimensions(result))
        assertTrue("the gain map is kept", hasGainmap(result))
        assertEquals("2024:06:15 10:30:00", ExifInterface(result).getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        output.cleanup()
    }

    @Test
    fun aMotionPhotoWithXmpMarkersComesBackAsTheOriginal() {
        val xmp =
            "http://ns.adobe.com/xap/1.0/\u0000<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF>" +
                "<rdf:Description GCamera:MotionPhoto=\"1\"/></rdf:RDF></x:xmpmeta>"
        val payload = xmp.toByteArray(Charsets.ISO_8859_1)
        val length = payload.size + 2
        val segment = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), length.toByte()) + payload
        val sample = sampleCopy().readBytes()
        val photo = File(work, "motion-xmp.jpg")
        photo.writeBytes(sample.copyOfRange(0, 2) + segment + sample.copyOfRange(2, sample.size))

        val output = optimise(photo)

        assertTrue(output.isOriginal)
        assertEquals("image/jpeg", output.mime)
        assertTrue(photo.readBytes().contentEquals(outputFile(output).readBytes()))
    }

    @Test
    fun aSamsungMotionPhotoWithItsVideoBeforeTheDirectoryComesBackAsTheOriginal() {
        // The whole JPEG, then Samsung's block with a 200 KB video, its directory and the footer; no Google XMP.
        val name = "MotionPhoto_Data".toByteArray()
        val block = littleEndian(8) { putShort(0).putShort(0x0a30).putInt(name.size) } + name + ByteArray(200_000)
        val directory =
            littleEndian(24) {
                put("SEFH".toByteArray()).putInt(107).putInt(1)
                putShort(0).putShort(0x0a30).putInt(24 + block.size).putInt(block.size)
            }
        val trailer = block + directory + littleEndian(4) { putInt(directory.size) } + "SEFT".toByteArray()
        val photo = File(work, "motion-samsung.jpg")
        photo.writeBytes(sampleCopy().readBytes() + trailer)

        val output = optimise(photo)

        assertTrue(output.isOriginal)
        assertTrue(photo.readBytes().contentEquals(outputFile(output).readBytes()))
    }

    @Test
    fun aHeicMotionPhotoWithAVideoBoxComesBackAsTheOriginal() {
        fun box(
            type: String,
            size: Int,
        ) = ByteBuffer.allocate(4).putInt(size + 8).array() + type.toByteArray() + ByteArray(size)
        val photo = File(work, "motion.heic")
        photo.writeBytes(box("ftyp", 12) + box("mdat", 1_500_000) + box("mpvd", 50_000))

        val output = optimise(photo, mime = "image/heic")

        assertTrue(output.isOriginal)
        assertEquals("image/heic", output.mime)
        assertTrue(photo.readBytes().contentEquals(outputFile(output).readBytes()))
    }

    @Test
    fun aCacheThatCannotBeWrittenUploadsTheOriginalAndLeavesNothing() {
        val original = sampleCopy()
        val out = File(work, "out").apply { mkdirs() }
        // A folder the app cannot write to stands for a full phone: the copy of the photo cannot be made.
        assertTrue(out.setWritable(false))
        try {
            val output = optimise(original)

            assertTrue(output.isOriginal)
            assertEquals("image/jpeg", output.mime)
            assertTrue(out.listFiles().orEmpty().isEmpty())
        } finally {
            out.setWritable(true)
        }
    }

    @Test
    fun anOriginalThatCannotBeReadForTheCopyStillFailsInsteadOfBeingUploaded() {
        val file = sampleCopy()
        // The motion photo check opens the file a few times first; the copy is the open after those.
        var opens = 0
        val counting =
            object : ByteSource {
                override val length = file.length()

                override fun open(offset: Long): InputStream = sourceOf(file).open(offset).also { opens++ }
            }
        isMotionPhoto(counting, "image/jpeg")
        val opensForTheCheck = opens
        opens = 0
        val failingCopy =
            object : ByteSource {
                override val length = file.length()

                override fun open(offset: Long): InputStream =
                    if (++opens <= opensForTheCheck) {
                        sourceOf(file).open(offset)
                    } else {
                        object : InputStream() {
                            override fun read(): Int = throw IOException("The file cannot be read")
                        }
                    }
            }

        val error = runCatching { runBlocking { optimiser().optimise(OptimiserInput(failingCopy, "image/jpeg")) {} } }.exceptionOrNull()

        assertTrue(error is IOException)
        assertTrue(File(work, "out").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun aSmallStronglyCompressedPhotoComesBackAsTheOriginalWithNoFileLeft() {
        val original = tinyJpeg()
        val output = optimise(original, preset = balanced.copy(photoWebpQuality = 100))

        assertTrue(output.isOriginal)
        assertEquals("image/jpeg", output.mime)
        assertEquals(original.length(), output.source.length)
        assertTrue(original.readBytes().contentEquals(outputFile(output).readBytes()))
        assertTrue(File(work, "out").listFiles().orEmpty().isEmpty())
    }

    // A small noisy picture saved as a JPEG at a low quality: the lossy WebP of its pixels at full quality is bigger.
    private fun tinyJpeg(): File {
        val random = Random(7)
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(IntArray(64 * 64) { 0xFF000000.toInt() or random.nextInt(0x1000000) }, 0, 64, 0, 0, 64, 64)
        return File(work, "tiny.jpg").also { file ->
            FileOutputStream(file).use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 20, it)) }
        }
    }

    private fun littleEndian(
        size: Int,
        fill: ByteBuffer.() -> Unit,
    ): ByteArray =
        ByteBuffer
            .allocate(size)
            .order(ByteOrder.LITTLE_ENDIAN)
            .apply(fill)
            .array()

    private fun hasGainmap(file: File): Boolean = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)).hasGainmap()

    // A noisy photo with a gain map, saved as an Ultra HDR JPEG at full quality so re-encoding makes it smaller.
    private fun ultraHdrPhoto(): File {
        val random = Random(1)
        val width = 1600
        val height = 1200
        val pixels = IntArray(width * height) { 0xFF000000.toInt() or random.nextInt(0x1000000) }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        val map = Bitmap.createBitmap(width / 4, height / 4, Bitmap.Config.ALPHA_8)
        map.eraseColor(0x80000000.toInt())
        bitmap.gainmap =
            Gainmap(map).apply {
                setRatioMax(4f, 4f, 4f)
            }
        return File(work, "ultra-hdr.jpg").also { file ->
            FileOutputStream(file).use { assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 100, it)) }
        }
    }
}
