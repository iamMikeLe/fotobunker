package app.fotobunker.optimise.photo

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import app.fotobunker.optimise.FileByteSource
import app.fotobunker.optimise.OptimisePreset
import app.fotobunker.optimise.Optimiser
import app.fotobunker.optimise.OptimiserInput
import app.fotobunker.optimise.OptimiserOutput
import app.fotobunker.optimise.copyToCache
import app.fotobunker.optimise.resultIsSmaller
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

/** A photo this optimiser wrote: [file] holds it, as WebP or, for an HDR photo, an Ultra HDR JPEG. */
private class EncodedPhoto(
    val file: File,
    val mime: String,
    val size: PixelSize,
    val ultraHdr: Boolean,
)

/** Where a photo is read from: a file in the cache, or the content URI it came from. */
private interface PhotoSource {
    fun exif(): ExifInterface

    fun imageSource(): ImageDecoder.Source
}

private class FilePhoto(
    private val file: File,
) : PhotoSource {
    override fun exif() = ExifInterface(file)

    override fun imageSource(): ImageDecoder.Source = ImageDecoder.createSource(file)
}

private class UriPhoto(
    private val resolver: ContentResolver,
    private val uri: Uri,
) : PhotoSource {
    // The tags are read when the ExifInterface is made, so the stream is closed straight after.
    override fun exif() = (resolver.openInputStream(uri) ?: throw IOException("The photo cannot be opened")).use { ExifInterface(it) }

    override fun imageSource(): ImageDecoder.Source = ImageDecoder.createSource(resolver, uri)
}

/**
 * Shrinks a still photo to the current preset: decoded with [ImageDecoder] (which turns the pixels upright), scaled
 * down to the preset's long side, saved as lossy WebP, or as an Ultra HDR JPEG when the photo has a gain map (Android
 * 14 and later). EXIF is copied across. The photo is decoded straight from the source's content URI through
 * [contentResolver] (null: never); only when there is none (or it cannot be opened) is it copied into [workDirectory] (the cache
 * folder) first. A photo that cannot be made smaller, that cannot be decoded, or that is a motion photo is uploaded as it is.
 */
class ImagePhotoOptimiser(
    private val workDirectory: File,
    private val contentResolver: ContentResolver?,
    private val preset: suspend () -> OptimisePreset,
) : Optimiser {
    override suspend fun optimise(
        input: OptimiserInput,
        onProgress: (Float) -> Unit,
    ): OptimiserOutput =
        withContext(Dispatchers.IO) {
            val original = OptimiserOutput(input.source, input.mime, isOriginal = true)
            if (input.mime !in SUPPORTED_MIMES) return@withContext original.also { onProgress(1f) }
            // A motion photo's video would be lost by re-encoding, so it goes up as it is.
            if (isMotionPhoto(input.source, input.mime)) return@withContext original.also { onProgress(1f) }
            val settings = preset()
            workDirectory.mkdirs()
            val copy = File(workDirectory, "original-${UUID.randomUUID()}")
            var made: File? = null
            try {
                val direct = contentResolver?.let { resolver -> input.source.contentUri?.let { UriPhoto(resolver, Uri.parse(it)) } }
                var attempt = direct?.let { encode(it, settings, onProgress) }
                if (attempt == null) {
                    // A cache that cannot take the copy (a nearly full phone) is no reason to fail: the original goes up.
                    if (!copyToCache(input.source, copy)) return@withContext original
                    onProgress(COPIED)
                    currentCoroutineContext().ensureActive()
                    attempt = encode(FilePhoto(copy), settings, onProgress)
                }
                val encoded = attempt
                made = encoded?.file
                currentCoroutineContext().ensureActive()
                if (encoded == null || !resultIsSmaller(encoded.file.length(), input.source.length)) return@withContext original
                made = null
                OptimiserOutput(
                    source = FileByteSource(encoded.file),
                    mime = encoded.mime,
                    isOriginal = false,
                    width = encoded.size.width,
                    height = encoded.size.height,
                    hdr = encoded.ultraHdr,
                    preset = settings.name,
                    cleanup = { encoded.file.delete() },
                )
            } finally {
                copy.delete()
                made?.delete()
                onProgress(1f)
            }
        }

    // Null when the photo cannot be decoded or written (or does not fit in memory): the original is uploaded.
    private suspend fun encode(
        photo: PhotoSource,
        settings: OptimisePreset,
        onProgress: (Float) -> Unit,
    ): EncodedPhoto? {
        var output: File? = null
        try {
            val exif = photo.exif()
            val bitmap =
                ImageDecoder.decodeBitmap(photo.imageSource()) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val size = targetSize(info.size.width, info.size.height, settings.photoLongSidePixels)
                    if (size != PixelSize(info.size.width, info.size.height)) decoder.setTargetSize(size.width, size.height)
                }
            onProgress(DECODED)
            currentCoroutineContext().ensureActive()
            val ultraHdr = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && bitmap.hasGainmap()
            val format = if (ultraHdr) Bitmap.CompressFormat.JPEG else webpFormat()
            val quality = if (ultraHdr) settings.hdrPhotoJpegQuality else settings.photoWebpQuality
            output = File(workDirectory, "photo-${UUID.randomUUID()}.${if (ultraHdr) "jpg" else "webp"}")
            val size = PixelSize(bitmap.width, bitmap.height)
            try {
                FileOutputStream(output).use { if (!bitmap.compress(format, quality, it)) throw IOException("The photo was not saved") }
            } finally {
                bitmap.recycle()
            }
            onProgress(ENCODED)
            copyExif(exif, output)
            return EncodedPhoto(output, if (ultraHdr) "image/jpeg" else "image/webp", size, ultraHdr).also { output = null }
        } catch (error: IOException) {
            return null // includes ImageDecoder.DecodeException
        } catch (error: SecurityException) {
            return null // access to the URI ended: the copy is tried, which fails cleanly if the file is out of reach too
        } catch (error: OutOfMemoryError) {
            return null
        } finally {
            output?.delete()
        }
    }

    // WEBP_LOSSY exists from Android 11; before that WEBP is lossy at any quality below 100.
    @Suppress("DEPRECATION")
    private fun webpFormat() =
        if (Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.R
        ) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            Bitmap.CompressFormat.WEBP
        }

    private companion object {
        // Animated formats (GIF, WebP) are left alone: decoding keeps only the first frame.
        val SUPPORTED_MIMES = setOf("image/jpeg", "image/png", "image/heic", "image/heif", "image/avif")
        const val COPIED = 0.1f
        const val DECODED = 0.5f
        const val ENCODED = 0.9f
    }
}
