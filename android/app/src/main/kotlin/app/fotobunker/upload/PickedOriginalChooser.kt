package app.fotobunker.upload

/** What the picker reports about a file the person chose. [takenAtMillis] is null when it does not say. */
data class PickedFile(
    val displayName: String,
    val bytes: Long,
    val mime: String?,
    val takenAtMillis: Long?,
)

/** A file of the media library that might be the original of a picked one. */
data class MediaStoreFile(
    val uri: String,
    val displayName: String,
    val bytes: Long,
    val mime: String?,
    val takenAtMillis: Long?,
)

/**
 * Decides which media library file, if any, is the original of a picked one. From Android 13 the photo picker
 * serves a copy with the location removed and no documented call maps it back, so the original is found by what
 * both sides report: file name and size (the copy is the same length), plus type and time taken when both know them.
 * Only exactly one match is trusted; none or several keep the picked copy, which is never the wrong file.
 */
object PickedOriginalChooser {
    /** [candidates] is asked only when the app may read originals at all, so no query runs without permission. */
    fun choose(
        picked: PickedFile,
        canReadOriginals: Boolean,
        candidates: () -> List<MediaStoreFile>,
    ): MediaStoreFile? {
        if (!canReadOriginals) return null
        return candidates().filter { matches(picked, it) }.singleOrNull()
    }

    private fun matches(
        picked: PickedFile,
        row: MediaStoreFile,
    ): Boolean =
        row.displayName == picked.displayName &&
            row.bytes == picked.bytes &&
            agree(picked.mime, row.mime) &&
            agree(picked.takenAtMillis, row.takenAtMillis)

    // An unknown value does not rule a file out; two known values must be equal.
    private fun <T> agree(
        first: T?,
        second: T?,
    ): Boolean = first == null || second == null || first == second
}
