package app.fotobunker.upload

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.IOException

/**
 * Finds the media library original of a picked file, when the app may read originals; see [PickedOriginalChooser]
 * for the rules. Uses only public calls: the picked file's own name and size, and a `MediaStore` query.
 */
class PickedOriginalLookup(
    private val context: Context,
) {
    private val resolver: ContentResolver = context.contentResolver

    /** Whether the person allowed full media access and photo locations, so an original can be read at all. */
    fun canReadOriginals(): Boolean = MediaPermissions.canReadOriginals(Build.VERSION.SDK_INT, grantedMediaPermissions(context))

    /** The address of the original, or [uri] when it is already a library file or no single original is found. */
    fun find(uri: String): String {
        if (isMediaLibraryUri(uri) || !canReadOriginals()) return uri
        val picked = describePicked(Uri.parse(uri)) ?: return uri
        return PickedOriginalChooser.choose(picked, canReadOriginals = true) { query(picked) }?.uri ?: uri
    }

    private fun describePicked(uri: Uri): PickedFile? =
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst() || cursor.isNull(0) || cursor.isNull(1)) return null
                PickedFile(cursor.getString(0), cursor.getLong(1), resolver.getType(uri), takenAt(uri))
            }
        } catch (error: SecurityException) {
            null
        } catch (error: IllegalArgumentException) {
            null
        } catch (error: UnsupportedOperationException) {
            null
        }

    // Only a provider that has the column tells; the picker usually does not.
    private fun takenAt(uri: Uri): Long? =
        try {
            resolver.query(uri, arrayOf(MediaStore.MediaColumns.DATE_TAKEN), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0).takeIf { it > 0 } else null
            }
        } catch (error: IllegalArgumentException) {
            null
        } catch (error: SecurityException) {
            null
        }

    // A cheap first filter on name and size; the chooser then decides from everything known.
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
                            MediaStore.MediaColumns.DATE_TAKEN,
                        ),
                        "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.SIZE} = ?",
                        arrayOf(picked.displayName, picked.bytes.toString()),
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
                                        takenAtMillis = if (cursor.isNull(4)) null else cursor.getLong(4).takeIf { it > 0 },
                                    ),
                                )
                            }
                        }
                    }.orEmpty()
            } catch (error: SecurityException) {
                emptyList() // Access ended between the permission check and the query.
            } catch (error: IOException) {
                emptyList()
            }
        }

    private companion object {
        val COLLECTIONS = listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
    }
}
