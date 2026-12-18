package app.fotobunker.upload.freespace

import app.fotobunker.upload.UploadItem

/** How many uploaded files could be removed from the phone, and how much space they take. */
data class FreeableTotals(
    val count: Int = 0,
    val bytes: Long = 0,
)

/**
 * Only a finished upload of a file that lives in the phone's media library can be freed. A file from the photo
 * picker is a copy the app cannot delete, so it never counts; nor does an item that has no checksum to verify.
 * The same rule is written in SQL in `UploadDao`.
 */
fun UploadItem.isFreeable(): Boolean =
    status.isFinished && !phoneCopyRemoved && !phoneCopyTrashed && sha256 != null && sourceUri.startsWith(MEDIA_LIBRARY_PREFIX)

private const val MEDIA_LIBRARY_PREFIX = "content://media/external"
