package app.fotobunker.optimise.photo

import app.fotobunker.upload.ByteSource
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val FOOTER_BYTES = 8L
private const val HEADER_BYTES = 12
private const val ENTRY_BYTES = 12
private const val MAX_DIRECTORY_BYTES = 0x10000L

// The block types ExifTool's Samsung tables put in the Video group: the embedded video (`MotionPhoto_Data`), the
// auto-play video and a surround shot's video.
private val VIDEO_TYPES = setOf(0x0a30, 0x0a33, 0x0201)

/**
 * Samsung's trailer ends a file written by its camera (a JPEG, or the `sefd` box of a HEIC) and lists the blocks
 * added after the image. All numbers are little-endian. The last 8 bytes are the length of the directory and `SEFT`;
 * the directory before them is `SEFH`, a version, a count and one 12-byte entry per block (zero, type, distance back,
 * size). A block of type 0x0a30 (`MotionPhoto_Data`), 0x0a33 (auto-play video) or 0x0201 (surround shot video) is a video, so the file is a motion photo.
 *
 * [end] is where the trailer ends: the file length, or the end of the `sefd` box. No `SEFT` means no trailer. A
 * trailer whose directory is invalid counts as a motion photo, because uploading it unchanged is the safe side.
 */
internal fun samsungTrailerHasVideo(
    source: ByteSource,
    end: Long,
): Boolean {
    if (end < FOOTER_BYTES) return false
    val footer = source.open(end - FOOTER_BYTES).use { it.readUpTo(FOOTER_BYTES.toInt()) }
    if (footer.size < FOOTER_BYTES || String(footer, 4, 4, Charsets.ISO_8859_1) != "SEFT") return false
    val length = footer.littleEndian().getInt(0).toLong() and 0xFFFFFFFFL
    if (length < HEADER_BYTES || length >= MAX_DIRECTORY_BYTES || length > end - FOOTER_BYTES) return true
    val directory = source.open(end - FOOTER_BYTES - length).use { it.readUpTo(length.toInt()) }
    if (directory.size < length || String(directory, 0, 4, Charsets.ISO_8859_1) != "SEFH") return true
    val numbers = directory.littleEndian()
    val count = numbers.getInt(8).toLong() and 0xFFFFFFFFL
    if (HEADER_BYTES + ENTRY_BYTES * count > length) return true
    return (0 until count.toInt()).any { (numbers.getShort(HEADER_BYTES + ENTRY_BYTES * it + 2).toInt() and 0xFFFF) in VIDEO_TYPES }
}

private fun ByteArray.littleEndian(): ByteBuffer = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN)
