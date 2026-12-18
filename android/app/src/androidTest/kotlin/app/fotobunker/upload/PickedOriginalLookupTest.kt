package app.fotobunker.upload

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

// Instrumented tests run on dex, which does not allow spaces in names, so these are camelCase.
class PickedOriginalLookupTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val inserted = mutableListOf<Uri>()
    private lateinit var work: File
    private lateinit var lookup: PickedOriginalLookup

    @Before
    fun prepare() {
        assumeTrue("needs the media permissions of Android 13 or later", Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        MediaPermissions.required(Build.VERSION.SDK_INT).forEach { permission ->
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, permission)
        }
        work = File(context.cacheDir, "lookup-test-${System.nanoTime()}").apply { mkdirs() }
        lookup = PickedOriginalLookup(context, AndroidMediaAccess(context)::open)
    }

    @After
    fun clean() {
        inserted.forEach { context.contentResolver.delete(it, null, null) }
        if (::work.isInitialized) work.deleteRecursively()
    }

    // A noisy picture, so the JPEG is large enough to have blocks in the middle.
    private fun jpeg(seed: Int): ByteArray {
        val random = java.util.Random(seed.toLong())
        val bitmap = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        for (x in 0 until 400) {
            for (y in 0 until 300) {
                bitmap.setPixel(
                    x,
                    y,
                    Color.rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256)),
                )
            }
        }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    // Same length, one byte different in the middle: a different file that fits on size and type.
    private fun changedInTheMiddle(bytes: ByteArray) = bytes.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }

    private fun addToLibrary(
        name: String,
        bytes: ByteArray,
    ): String {
        val values =
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/fb14b-test")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        val uri = checkNotNull(context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        inserted += uri
        checkNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(bytes) }
        // Ending the pending state makes the media store read the file, so its size and pixel size are known.
        context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        return uri.toString()
    }

    private fun pick(bytes: ByteArray): String {
        context.contentResolver.call(
            FakePickerProvider.URI,
            "serve",
            null,
            Bundle().apply { putByteArray(FakePickerProvider.BYTES, bytes) },
        )
        return FakePickerProvider.URI.toString()
    }

    @Test
    fun theOriginalIsFoundWhenTwoRowsHaveTheSameSizeButOnlyOneHasTheSameBytes() {
        val bytes = jpeg(1)
        addToLibrary("other.jpg", changedInTheMiddle(bytes))
        val original = addToLibrary("IMG_FB14B_1.jpg", bytes)

        assertEquals(original, lookup.find(pick(bytes)))
    }

    @Test
    fun thePickedCopyIsKeptWhenTheTrueOriginalIsMissingAndAnotherFileFitsOnSize() {
        val bytes = jpeg(2)
        addToLibrary("other.jpg", changedInTheMiddle(bytes))
        val picked = pick(bytes)

        assertEquals(picked, lookup.find(picked))
    }

    @Test
    fun thePickedCopyIsKeptWhenTwoRowsAreEquallyGood() {
        val bytes = jpeg(3)
        addToLibrary("a.jpg", bytes)
        addToLibrary("b.jpg", bytes)
        val picked = pick(bytes)

        assertEquals(picked, lookup.find(picked))
    }
}
