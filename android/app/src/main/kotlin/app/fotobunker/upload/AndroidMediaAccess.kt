package app.fotobunker.upload

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/** Reads picked and camera files through the content resolver, so no storage path is ever needed. */
class AndroidMediaAccess(
    context: Context,
) : MediaAccess {
    private val resolver: ContentResolver = context.contentResolver
    private val metadataReader = MediaMetadataReader(context)
    private val pickedOriginals = PickedOriginalLookup(context, ::open)
    private val originals =
        OriginalUriResolver(
            holdsMediaLocation = {
                context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED
            },
            originalOf = { MediaStore.setRequireOriginal(Uri.parse(it)).toString() },
            canOpen = ::canOpenDescriptor,
        )

    private fun canOpenDescriptor(uri: String): Boolean =
        try {
            resolver.openFileDescriptor(Uri.parse(uri), "r")?.use { true } ?: false
        } catch (error: UnsupportedOperationException) {
            false
        } catch (error: SecurityException) {
            false
        } catch (error: IOException) {
            false
        }

    override fun resolvePicked(uri: String): String = pickedOriginals.find(uri)

    override fun describe(uri: String): MediaDescription {
        val parsed = Uri.parse(originals.resolve(uri))
        val mime = resolver.getType(parsed) ?: throw SourceUnavailableException("The file is no longer available")
        var name: String? = null
        var bytes = -1L
        try {
            resolver.query(parsed, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    name = cursor.getString(0)
                    bytes = if (cursor.isNull(1)) -1L else cursor.getLong(1)
                }
            }
        } catch (error: SecurityException) {
            throw SourceUnavailableException("Access to the file ended", error)
        }
        return MediaDescription(name ?: parsed.lastPathSegment ?: "file", mime, bytes.takeIf { it >= 0 } ?: open(uri).length)
    }

    override fun open(uri: String): ByteSource {
        val parsed = Uri.parse(originals.resolve(uri))
        val length = openDescriptor(parsed).use { it.statSize }
        if (length < 0) throw SourceUnavailableException("The size of the file is unknown")
        return object : ByteSource {
            override val length = length
            override val contentUri: String = parsed.toString()

            // A seekable stream, so the chunk at 3 GB does not read the 3 GB before it.
            override fun open(offset: Long): InputStream {
                val descriptor = openDescriptor(parsed)
                return try {
                    val stream = FileInputStream(descriptor.fileDescriptor)
                    stream.channel.position(offset)
                    object : FilterInputStream(stream) {
                        override fun close() {
                            try {
                                super.close()
                            } finally {
                                descriptor.close()
                            }
                        }
                    }
                } catch (error: IOException) {
                    descriptor.close()
                    throw error
                }
            }
        }
    }

    override fun readsOriginal(uri: String): Boolean = originals.readsOriginal(uri)

    override fun keepAccess(uri: String) {
        try {
            resolver.takePersistableUriPermission(Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (error: SecurityException) {
            // Not every provider offers a lasting grant (the photo picker's lasts until the phone restarts).
        } catch (error: IllegalArgumentException) {
            // The same, for a URI that is not a document.
        }
    }

    override fun inspect(
        uri: String,
        kind: MediaKind,
    ): MediaDetails = metadataReader.read(Uri.parse(originals.resolve(uri)), kind)

    private fun openDescriptor(uri: Uri): ParcelFileDescriptor =
        try {
            resolver.openFileDescriptor(uri, "r")
        } catch (error: java.io.FileNotFoundException) {
            throw SourceUnavailableException("The file is no longer available", error)
        } catch (error: SecurityException) {
            throw SourceUnavailableException("Access to the file ended", error)
        } ?: throw SourceUnavailableException("The file cannot be opened")
}
