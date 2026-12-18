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
 * Narrows the media library to the files that might be the original of a picked one. From Android 13 the photo picker
 * serves a copy with the location removed and no documented call maps it back, so the original is found by what
 * both sides report: the same size (the copy is as long as the original), type, pixel size and, when both give
 * one, time taken. When several files still fit, the real file name narrows them if it can. The caller then
 * compares the bytes ([SampledBlocks]) and trusts a file only when exactly one is the same; otherwise the picked
 * copy is kept, which is never the wrong file.
 */
object PickedOriginalChooser {
    fun fitting(
        picked: PickedFile,
        candidates: List<MediaStoreFile>,
    ): List<MediaStoreFile> {
        val fitting = candidates.filter { fits(picked, it) }
        return fitting.filter { it.displayName == picked.displayName }.ifEmpty { fitting }
    }

    private fun fits(
        picked: PickedFile,
        row: MediaStoreFile,
    ): Boolean =
        row.bytes == picked.bytes &&
            agree(picked.mime, row.mime) &&
            agree(picked.width, row.width) &&
            agree(picked.height, row.height) &&
            agree(picked.takenAtMillis, row.takenAtMillis)

    // An unknown value does not rule a file out; two known values must be equal.
    private fun <T> agree(
        first: T?,
        second: T?,
    ): Boolean = first == null || second == null || first == second
}
