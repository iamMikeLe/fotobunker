package app.fotobunker.optimise.photo

import app.fotobunker.upload.ByteSource
import java.nio.ByteBuffer

private const val MAX_BOXES = 256
private const val SHORT_HEADER = 8
private const val LONG_HEADER = 16

/**
 * Walks the top-level boxes of a HEIC, HEIF or AVIF file (big-endian size, 4-letter type, a 64-bit size when the size
 * is 1, size 0 meaning to the end of the file) and says whether one holds a video: `mpvd` (a motion photo's video),
 * a top-level `moov`, or a `sefd` box whose Samsung trailer lists one. The `mdat` data is skipped, never read. A box
 * that is too small, runs past the end of the file, or more than 256 boxes count as a motion photo, because uploading
 * the file unchanged is the safe side.
 */
internal fun isoBoxesHaveVideo(source: ByteSource): Boolean {
    val total = source.length
    var position = 0L
    repeat(MAX_BOXES) {
        if (position == total) return false
        val header = source.open(position).use { it.readUpTo(LONG_HEADER) }
        if (header.size < SHORT_HEADER) return true
        val type = String(header, 4, 4, Charsets.ISO_8859_1)
        if (type == "mpvd") return true
        var size = ByteBuffer.wrap(header).getInt(0).toLong() and 0xFFFFFFFFL
        var headerSize = SHORT_HEADER
        if (size == 1L) {
            if (header.size < LONG_HEADER) return true
            size = ByteBuffer.wrap(header).getLong(SHORT_HEADER)
            headerSize = LONG_HEADER
        } else if (size == 0L) {
            size = total - position
        }
        // A 64-bit size above Long.MAX_VALUE is negative here, so it fails the first test.
        if (size < headerSize || size > total - position) return true
        if (type == "moov") return true
        if (type == "sefd" && samsungTrailerHasVideo(source, position + size)) return true
        position += size
    }
    return position != total
}
