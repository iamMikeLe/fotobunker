package app.fotobunker.optimise.photo

import app.fotobunker.upload.ByteSource
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream

private const val XMP_HEADER = "http://ns.adobe.com/xap/1.0/\u0000"
private const val EXTENDED_XMP_HEADER = "http://ns.adobe.com/xmp/extension/\u0000"

// An extended XMP segment continues with a 32-byte GUID, the full length and this chunk's offset, then the data.
private const val EXTENDED_XMP_DATA_START = 35 + 32 + 4 + 4
private const val HEAD_BYTES = 1024 * 1024

private const val MARKER_PREFIX = 0xFF
private const val START_OF_IMAGE = 0xD8
private const val START_OF_SCAN = 0xDA
private const val END_OF_IMAGE = 0xD9
private const val XMP_SEGMENT = 0xE1
private const val RESTART_FIRST = 0xD0
private const val RESTART_LAST = 0xD7
private const val TEMPORARY = 0x01

/**
 * True when the file is a motion photo (a JPEG, HEIC or AVIF with a short video inside), which is uploaded unchanged
 * because re-encoding would drop the video. Two kinds of evidence:
 *
 * - The file's structure, which always wins: Samsung's trailer directory lists an embedded video (see
 *   [samsungTrailerHasVideo]), or a HEIC or AVIF has a video box (see [isoBoxesHaveVideo]).
 * - The XMP markers `GCamera:MotionPhoto`, `GCamera:MicroVideo`, `Camera:MotionPhoto` (value 1), an item with the
 *   semantic `MotionPhoto` or a non-zero `MicroVideoOffset` (see [xmpSaysMotion]). In a JPEG they are read from the XMP
 *   segments of the header, the extended ones included; in a HEIC or AVIF the first megabyte is searched. An
 *   indicator of 0 is a still photo only when there is no item, offset or embedded video.
 *
 * Only headers, boxes and the directory are read, never the whole file. A file that cannot be read (other than being
 * cut short) counts as a motion photo, because uploading it unchanged is the safe side.
 */
fun isMotionPhoto(
    source: ByteSource,
    mime: String,
): Boolean =
    try {
        when (mime) {
            "image/jpeg" -> samsungTrailerHasVideo(source, source.length) || jpegXmpSaysMotion(source)
            "image/heic", "image/heif", "image/avif" -> isoBoxesHaveVideo(source) || headXmpSaysMotion(source)
            else -> false
        }
    } catch (error: IOException) {
        true // cannot be read: uploaded unchanged
    }

private fun headXmpSaysMotion(source: ByteSource): Boolean {
    val head = source.open(0).use { it.readUpTo(HEAD_BYTES) }
    return xmpSaysMotion(String(head, Charsets.ISO_8859_1))
}

// Walks the JPEG header segment by segment up to the image data, so only the XMP segments are read.
private fun jpegXmpSaysMotion(source: ByteSource): Boolean =
    DataInputStream(source.open(0).buffered()).use { input ->
        val xmp = StringBuilder()
        try {
            collectXmp(input, xmp)
        } catch (error: EOFException) {
            // a cut-short file: judged by the XMP read so far
        }
        xmpSaysMotion(xmp.toString())
    }

private fun collectXmp(
    input: DataInputStream,
    xmp: StringBuilder,
) {
    if (input.readUnsignedByte() != MARKER_PREFIX || input.readUnsignedByte() != START_OF_IMAGE) return
    while (xmp.length < HEAD_BYTES) {
        var marker = input.readUnsignedByte()
        if (marker != MARKER_PREFIX) return
        while (marker == MARKER_PREFIX) marker = input.readUnsignedByte()
        if (marker == START_OF_SCAN || marker == END_OF_IMAGE) return
        if (marker in RESTART_FIRST..RESTART_LAST || marker == TEMPORARY) continue
        val length = input.readUnsignedShort() - 2
        if (length < 0) return
        if (marker == XMP_SEGMENT) {
            val text = String(ByteArray(length).also { input.readFully(it) }, Charsets.ISO_8859_1)
            // Only the data is kept, so a marker split across two extended segments is found.
            if (text.startsWith(XMP_HEADER)) {
                xmp.append(text, XMP_HEADER.length, text.length)
            } else if (text.startsWith(EXTENDED_XMP_HEADER) && text.length >= EXTENDED_XMP_DATA_START) {
                xmp.append(text, EXTENDED_XMP_DATA_START, text.length)
            }
        } else {
            input.skipFully(length)
        }
    }
}

private fun InputStream.skipFully(count: Int) {
    var left = count.toLong()
    while (left > 0) {
        val skipped = skip(left)
        if (skipped <= 0) {
            if (read() < 0) throw EOFException()
            left--
        } else {
            left -= skipped
        }
    }
}

// readNBytes needs Android 13; the minimum is 10.
internal fun InputStream.readUpTo(count: Int): ByteArray {
    val buffer = ByteArray(count)
    var filled = 0
    while (filled < count) {
        val read = read(buffer, filled, count - filled)
        if (read < 0) break
        filled += read
    }
    return buffer.copyOf(filled)
}
