package app.fotobunker.upload

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** The item with the original's checksum and the details read from the file (when it was taken, its size, place). */
internal suspend fun hashOriginal(
    item: UploadItem,
    media: MediaAccess,
    reporter: ProgressReporter,
): UploadItem {
    val source = media.open(item.sourceUri)
    val context = currentCoroutineContext()
    // Checked at every piece, so cancelling stops the reading of a large file too.
    val hash =
        source.open(0).use { stream ->
            Sha256Hasher.hex(stream) {
                context.ensureActive()
                reporter.report(it, source.length)
            }
        }
    val details = media.inspect(item.sourceUri, item.kind)
    return item.copy(
        sha256 = hash,
        originalBytes = source.length,
        takenAtMillis = details.takenAt.toEpochMilli(),
        timezone = details.timezone,
        width = details.width,
        height = details.height,
        durationMillis = details.durationMillis,
        hdr = details.hdr,
        latitude = details.latitude,
        longitude = details.longitude,
    )
}
