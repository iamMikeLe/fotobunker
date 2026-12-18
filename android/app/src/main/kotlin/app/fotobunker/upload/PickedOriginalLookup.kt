package app.fotobunker.upload

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns

/**
 * Finds the media library original of a picked file, when the app may read originals; see [PickedOriginalChooser]
 * for the rules. Uses only public calls: the columns the picked file reports about itself, and a `MediaStore` query.
 */
class PickedOriginalLookup(
    private val context: Context,
    /** Opens a file for reading, to compare the bytes of the picked copy and the found original. */
    private val open: (String) -> ByteSource,
) {
    private val resolver: ContentResolver = context.contentResolver

    /** Whether the person allowed full media access and photo locations, so an original can be read at all. */
    fun canReadOriginals(): Boolean = MediaPermissions.canReadOriginals(Build.VERSION.SDK_INT, grantedMediaPermissions(context))

    /** The address of the original, or [uri] when it is already a library file or no single original is found. */
    fun find(uri: String): String {
        if (isMediaLibraryUri(uri) || !canReadOriginals()) return uri
        val picked = describePicked(Uri.parse(uri)) ?: return uri
        // The size, type and pixels can fit an unrelated file when the true original is out of reach (a cloud item,
        // a trashed or half-written file); the bytes decide, and only exactly one file may be the same.
        val same = PickedOriginalChooser.fitting(picked, query(picked)).filter { sameBytes(uri, it.uri) }
        return same.singleOrNull()?.uri ?: uri
    }

    private fun sameBytes(
        picked: String,
        original: String,
    ): Boolean =
        try {
            SampledBlocks.match(open(picked), open(original))
        } catch (error: SourceUnavailableException) {
            false
        }

    private fun describePicked(uri: Uri): PickedFile? =
        try {
            val columns =
                arrayOf(
                    OpenableColumns.DISPLAY_NAME,
                    OpenableColumns.SIZE,
                    MediaStore.MediaColumns.WIDTH,
                    MediaStore.MediaColumns.HEIGHT,
                    MediaStore.MediaColumns.DATE_TAKEN,
                )
            // A provider that lacks a column (a document provider has no pixel size) answers without it.
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return null
                val values = columns.associateWith { cursor.getColumnIndex(it) }

                fun long(column: String) = values.getValue(column).takeIf { it >= 0 && !cursor.isNull(it) }?.let(cursor::getLong)
                PickedFile(
                    displayName = values.getValue(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let(cursor::getString) ?: return null,
                    bytes = long(OpenableColumns.SIZE) ?: return null,
                    mime = resolver.getType(uri),
                    width = long(MediaStore.MediaColumns.WIDTH)?.toInt()?.takeIf { it > 0 },
                    height = long(MediaStore.MediaColumns.HEIGHT)?.toInt()?.takeIf { it > 0 },
                    takenAtMillis = long(MediaStore.MediaColumns.DATE_TAKEN)?.takeIf { it > 0 },
                )
            }
        } catch (error: SecurityException) {
            null
        } catch (error: IllegalArgumentException) {
            null
        } catch (error: UnsupportedOperationException) {
            null
        }

    // A first filter on size, which is the same for the copy and the original; the chooser decides from the rest.
    private fun query(picked: PickedFile): List<MediaStoreFile> =
        COLLECTIONS.flatMap { collection ->
            try {
                resolver
                    .query(
                        collection,
                        arrayOf(
                            MediaStore.MediaColumns._ID,
                            MediaStore.MediaColumns.DISPLAY_NAME,
                            MediaStore.MediaColumns.SIZE,
                            MediaStore.MediaColumns.MIME_TYPE,
                            MediaStore.MediaColumns.WIDTH,
                            MediaStore.MediaColumns.HEIGHT,
                            MediaStore.MediaColumns.DATE_TAKEN,
                            MediaStore.MediaColumns.DATE_MODIFIED,
                        ),
                        "${MediaStore.MediaColumns.SIZE} = ?",
                        arrayOf(picked.bytes.toString()),
                        null,
                    )?.use { cursor ->
                        buildList {
                            while (cursor.moveToNext()) {
                                add(
                                    MediaStoreFile(
                                        uri = ContentUris.withAppendedId(collection, cursor.getLong(0)).toString(),
                                        displayName = cursor.getString(1) ?: continue,
                                        bytes = cursor.getLong(2),
                                        mime = cursor.getString(3),
                                        width = cursor.getInt(4).takeIf { it > 0 },
                                        height = cursor.getInt(5).takeIf { it > 0 },
                                        // The picker reports the modified time when no time taken is stored.
                                        takenAtMillis =
                                            cursor.getLong(6).takeIf { it > 0 }
                                                ?: cursor.getLong(7).takeIf { it > 0 }?.let { it * MILLIS_PER_SECOND },
                                    ),
                                )
                            }
                        }
                    }.orEmpty()
            } catch (error: SecurityException) {
                emptyList() // Access ended between the permission check and the query.
            }
        }

    private companion object {
        const val MILLIS_PER_SECOND = 1000L
        val COLLECTIONS = listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
    }
}
