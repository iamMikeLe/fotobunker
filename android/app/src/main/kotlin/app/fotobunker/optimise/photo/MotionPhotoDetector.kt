package app.fotobunker.optimise.photo

import app.fotobunker.upload.ByteSource
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream

private const val XMP_HEADER = "http://ns.adobe.com/xap/1.0/\u0000"
private const val SAMSUNG_MARKER = "MotionPhoto_Data"
private const val SAMSUNG_TAIL_BYTES = 64 * 1024L
private const val HEAD_BYTES = 1024 * 1024

private const val MARKER_PREFIX = 0xFF
private const val START_OF_IMAGE = 0xD8
private const val START_OF_SCAN = 0xDA
private const val END_OF_IMAGE = 0xD9
private const val XMP_SEGMENT = 0xE1
private const val RESTART_FIRST = 0xD0
private const val RESTART_LAST = 0xD7
private const val TEMPORARY = 0x01

// An attribute (GCamera:MotionPhoto="1") or an element (<GCamera:MotionPhoto>1</GCamera:MotionPhoto>) with value 1.
private val XMP_MARKER =
    Regex("""[A-Za-z]+:(?:MotionPhoto|MicroVideo)(?:\s*=\s*["']1["']|\s*>\s*1\s*<)""")

/**
 * True when the file is a motion photo (a still with a short video inside), which is uploaded unchanged because
 * re-encoding would drop the video. Looks for the XMP markers (`GCamera:MotionPhoto`, `GCamera:MicroVideo`,
 * `Camera:MotionPhoto` with value 1) and Samsung's `MotionPhoto_Data` block, which is listed near the end of the
 * file. Only a few kilobytes are read, never the whole file.
 *
 * JPEG: the XMP segments are read from the header. HEIC and HEIF keep their XMP in a box with no fixed place, so the
 * first megabyte is searched instead; a motion photo whose XMP lies further in is not detected. A file that cannot be
 * read (other than being cut short) counts as a motion photo, because uploading it unchanged is the safe side.
 */
fun isMotionPhoto(
    source: ByteSource,
    mime: String,
): Boolean =
    try {
        when (mime) {
            "image/jpeg" -> hasXmpMarker(source) || hasSamsungBlock(source)
            "image/heic", "image/heif" -> hasMarkerInHead(source) || hasSamsungBlock(source)
            else -> false
        }
    } catch (error: IOException) {
        true // cannot be read: uploaded unchanged
    }

private fun hasSamsungBlock(source: ByteSource): Boolean {
    val start = maxOf(0L, source.length - SAMSUNG_TAIL_BYTES)
    val tail = source.open(start).use { it.readUpTo(SAMSUNG_TAIL_BYTES.toInt()) }
    return String(tail, Charsets.ISO_8859_1).contains(SAMSUNG_MARKER)
}

private fun hasMarkerInHead(source: ByteSource): Boolean {
    val head = source.open(0).use { it.readUpTo(HEAD_BYTES) }
    return XMP_MARKER.containsMatchIn(String(head, Charsets.ISO_8859_1))
}

// Walks the JPEG header segment by segment up to the image data, so only the XMP segments are read.
private fun hasXmpMarker(source: ByteSource): Boolean =
    DataInputStream(source.open(0).buffered()).use { input ->
        try {
            xmpSegmentsHaveMarker(input)
        } catch (error: EOFException) {
            false
        }
    }

private fun xmpSegmentsHaveMarker(input: DataInputStream): Boolean {
    if (input.readUnsignedByte() != MARKER_PREFIX || input.readUnsignedByte() != START_OF_IMAGE) return false
    while (true) {
        var marker = input.readUnsignedByte()
        if (marker != MARKER_PREFIX) return false
        while (marker == MARKER_PREFIX) marker = input.readUnsignedByte()
        if (marker == START_OF_SCAN || marker == END_OF_IMAGE) return false
        if (marker in RESTART_FIRST..RESTART_LAST || marker == TEMPORARY) continue
        val length = input.readUnsignedShort() - 2
        if (length < 0) return false
        if (marker == XMP_SEGMENT) {
            if (xmpSegmentHasMarker(input, length)) return true
        } else {
            input.skipFully(length)
        }
    }
}

// Reads the whole segment; true when it is the main XMP packet and carries a marker.
private fun xmpSegmentHasMarker(
    input: DataInputStream,
    length: Int,
): Boolean {
    val payload = ByteArray(length).also { input.readFully(it) }
    val text = String(payload, Charsets.ISO_8859_1)
    return text.startsWith(XMP_HEADER) && XMP_MARKER.containsMatchIn(text)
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
private fun InputStream.readUpTo(count: Int): ByteArray {
    val buffer = ByteArray(count)
    var filled = 0
    while (filled < count) {
        val read = read(buffer, filled, count - filled)
        if (read < 0) break
        filled += read
    }
    return buffer.copyOf(filled)
}
