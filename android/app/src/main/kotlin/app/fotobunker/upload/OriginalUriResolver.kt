package app.fotobunker.upload

/**
 * Picks the address a file is read from. A `MediaStore` file read through its plain address has its location
 * removed from the EXIF when the app cannot see locations, so the bytes would not be the camera's file; with
 * the permission it is asked for through the "original" address. The same answer is used for the size, the
 * hash, the metadata and the upload, so the checksum matches the bytes that go out.
 */
class OriginalUriResolver(
    private val holdsMediaLocation: () -> Boolean,
    private val originalOf: (String) -> String,
    private val canOpen: (String) -> Boolean,
) {
    fun resolve(uri: String): String {
        if (!isMediaStoreFile(uri) || !holdsMediaLocation()) return uri
        val original = originalOf(uri)
        return if (canOpen(original)) original else uri
    }

    /**
     * Whether [resolve] gives the original. When it does not, the bytes read are the system's copy with the
     * location removed, which is not the camera's file; such a file must never be deleted after it was uploaded.
     */
    fun readsOriginal(uri: String): Boolean = !isMediaStoreFile(uri) || (holdsMediaLocation() && canOpen(originalOf(uri)))

    private fun isMediaStoreFile(uri: String) = isMediaLibraryUri(uri)
}

/** Whether [uri] is a file of the phone's media library (not a picker or document copy). */
internal fun isMediaLibraryUri(uri: String): Boolean = uri.startsWith("content://media/external")
