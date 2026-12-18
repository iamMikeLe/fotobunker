package app.fotobunker.upload

/**
 * What the picker reports about a file the person chose. From Android 13 its name is made up from an id, so only
 * the size, type and pixel size can be trusted to describe the original; [takenAtMillis] and the unknowns are null.
 */
data class PickedFile(
    val displayName: String,
    val bytes: Long,
    val mime: String?,
    val width: Int?,
    val height: Int?,
    val takenAtMillis: Long?,
)

/** A file of the media library that might be the original of a picked one. */
data class MediaStoreFile(
    val uri: String,
    val displayName: String,
    val bytes: Long,
    val mime: String?,
    val width: Int?,
    val height: Int?,
    val takenAtMillis: Long?,
)

/**
 * Decides which media library file, if any, is the original of a picked one. From Android 13 the photo picker
 * serves a copy with the location removed and no documented call maps it back, so the original is found by what
 * both sides report: the same size (the copy is as long as the original), type and pixel size. When several files
 * still fit, the real file name and then the time taken pick one if they can. Only exactly one match is trusted;
 * none or several keep the picked copy, which is never the wrong file.
 */
object PickedOriginalChooser {
    /** [candidates] is asked only when the app may read originals at all, so no query runs without permission. */
    fun choose(
        picked: PickedFile,
        canReadOriginals: Boolean,
        candidates: () -> List<MediaStoreFile>,
    ): MediaStoreFile? {
        if (!canReadOriginals) return null
        val fitting = candidates().filter { fits(picked, it) }
        val byName = fitting.filter { it.displayName == picked.displayName }.ifEmpty { fitting }
        val byTime = byName.filter { picked.takenAtMillis != null && it.takenAtMillis == picked.takenAtMillis }.ifEmpty { byName }
        return byTime.singleOrNull()
    }

    private fun fits(
        picked: PickedFile,
        row: MediaStoreFile,
    ): Boolean =
        row.bytes == picked.bytes &&
            agree(picked.mime, row.mime) &&
            agree(picked.width, row.width) &&
            agree(picked.height, row.height)

    // An unknown value does not rule a file out; two known values must be equal.
    private fun <T> agree(
        first: T?,
        second: T?,
    ): Boolean = first == null || second == null || first == second
}
