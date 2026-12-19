package app.fotobunker.optimise.photo

import app.fotobunker.upload.ByteSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MotionPhotoDetectorTest {
    private val video = ByteArray(200_000) { 7 }

    private fun source(bytes: ByteArray) =
        object : ByteSource {
            override val length = bytes.size.toLong()

            override fun open(offset: Long): InputStream = bytes.inputStream().also { it.skip(offset) }
        }

    private fun detect(
        bytes: ByteArray,
        mime: String = "image/jpeg",
    ) = isMotionPhoto(source(bytes), mime)

    private fun xmp(description: String) =
        "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">" +
            "<rdf:Description xmlns:GCamera=\"http://ns.google.com/photos/1.0/camera/\" $description</rdf:RDF></x:xmpmeta>"

    private fun segment(
        marker: Int,
        payload: ByteArray,
    ): ByteArray {
        val length = payload.size + 2
        return byteArrayOf(0xFF.toByte(), marker.toByte(), (length shr 8).toByte(), length.toByte()) + payload
    }

    private fun xmpSegment(packet: String) = segment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000$packet".toByteArray(Charsets.ISO_8859_1))

    /** A small JPEG: start, [segments] in the header, a scan, the end marker, then [after] (what a camera appends). */
    private fun jpeg(
        vararg segments: ByteArray,
        after: ByteArray = ByteArray(0),
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        out.write(segment(0xE0, ByteArray(14)))
        segments.forEach { out.write(it) }
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0, 2))
        out.write(ByteArray(100) { 1 })
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        out.write(after)
        return out.toByteArray()
    }

    private fun jpegWithXmp(description: String) = jpeg(xmpSegment(xmp(description)))

    private fun littleEndian(
        size: Int,
        fill: ByteBuffer.() -> Unit,
    ): ByteArray =
        ByteBuffer
            .allocate(size)
            .order(ByteOrder.LITTLE_ENDIAN)
            .apply(fill)
            .array()

    /** Samsung's block, directory and footer: one 12-byte entry per type, each pointing at the block. */
    private fun samsungTrailer(
        blockBody: ByteArray = video,
        vararg types: Int,
    ): ByteArray {
        val name = "MotionPhoto_Data".toByteArray()
        val block = littleEndian(8) { putShort(0).putShort(0x0a30).putInt(name.size) } + name + blockBody
        val directoryLength = 12 + 12 * types.size
        val directory =
            littleEndian(directoryLength) {
                put("SEFH".toByteArray()).putInt(107).putInt(types.size)
                types.forEach { putShort(0).putShort(it.toShort()).putInt(directoryLength + block.size).putInt(block.size) }
            }
        return block + directory + littleEndian(4) { putInt(directoryLength) } + "SEFT".toByteArray()
    }

    private fun box(
        type: String,
        payload: ByteArray = ByteArray(0),
    ) = ByteBuffer.allocate(4).putInt(payload.size + 8).array() + type.toByteArray() + payload

    private fun largeBox(
        type: String,
        payload: ByteArray,
    ) = ByteBuffer
        .allocate(16)
        .putInt(1)
        .put(type.toByteArray())
        .putLong(payload.size + 16L)
        .array() + payload

    private val heicStart = box("ftyp", "heic".toByteArray() + ByteArray(8)) + box("meta", ByteArray(100))
    private val bigData = ByteArray(1_300_000)

    // Google motion photo markers

    @Test
    fun `Google motion photo attribute is detected`() {
        assertTrue(detect(jpegWithXmp("GCamera:MotionPhoto=\"1\" GCamera:MotionPhotoVersion=\"1\"/>")))
    }

    @Test
    fun `Google micro video attribute is detected`() {
        assertTrue(detect(jpegWithXmp("GCamera:MicroVideo=\"1\" GCamera:MicroVideoVersion=\"1\"/>")))
    }

    @Test
    fun `Camera namespace attribute is detected`() {
        assertTrue(detect(jpegWithXmp("Camera:MotionPhoto='1'/>")))
    }

    @Test
    fun `element form is detected`() {
        assertTrue(detect(jpegWithXmp("><GCamera:MotionPhoto>1</GCamera:MotionPhoto></rdf:Description>")))
    }

    @Test
    fun `any namespace prefix is accepted`() {
        assertTrue(detect(jpegWithXmp("ns1:MotionPhoto=\"1\"/>")))
    }

    @Test
    fun `a MotionPhoto item semantic is detected`() {
        assertTrue(detect(jpegWithXmp("><Container:Item Item:Semantic=\"MotionPhoto\" Item:Mime=\"video/mp4\"/></rdf:Description>")))
    }

    @Test
    fun `a MotionPhoto item counts even when the indicator is 0 and a video is appended`() {
        val itemXmp = "GCamera:MotionPhoto=\"0\"><Item:Semantic>MotionPhoto</Item:Semantic></rdf:Description>"
        assertTrue(detect(jpeg(xmpSegment(xmp(itemXmp)), after = box("ftyp", "mp42".toByteArray()) + video)))
    }

    @Test
    fun `a non-zero MicroVideoOffset counts even when MicroVideo is 0`() {
        assertTrue(detect(jpeg(xmpSegment(xmp("GCamera:MicroVideo=\"0\" GCamera:MicroVideoOffset=\"123456\"/>")), after = video)))
    }

    @Test
    fun `a zero MicroVideoOffset with MicroVideo at 0 is a still photo`() {
        assertFalse(detect(jpegWithXmp("GCamera:MicroVideo=\"0\" GCamera:MicroVideoOffset=\"0\"/>")))
    }

    @Test
    fun `a marker in extended XMP is detected`() {
        val guid = ByteArray(32) { 'A'.code.toByte() } + ByteArray(8)
        val packet = "<rdf:Description GCamera:MotionPhoto=\"1\"/>".toByteArray()
        val extended = segment(0xE1, "http://ns.adobe.com/xmp/extension/\u0000".toByteArray() + guid + packet)
        assertTrue(detect(jpeg(xmpSegment(xmp("GCamera:Other=\"1\"/>")), extended)))
    }

    @Test
    fun `a marker split across two extended XMP segments is detected`() {
        fun extended(data: String) =
            segment(
                0xE1,
                "http://ns.adobe.com/xmp/extension/\u0000".toByteArray() + ByteArray(40) + data.toByteArray(),
            )
        assertTrue(detect(jpeg(extended("<rdf:Description GCamera:MotionPh"), extended("oto=\"1\"/>"))))
    }

    @Test
    fun `an XMP segment shorter than its header is skipped`() {
        assertFalse(
            detect(
                jpeg(
                    segment(0xE1, "http://ns.adobe.com/xmp/extension/\u0000".toByteArray() + ByteArray(10)),
                    segment(0xE1, "http://ns".toByteArray()),
                ),
            ),
        )
    }

    @Test(timeout = 20_000)
    fun `a megabyte of word characters is searched in linear time`() {
        val letters = ByteArray(1_048_000) { 'a'.code.toByte() }
        assertFalse(detect(heicStart + box("mdat", letters), "image/heic"))
        assertFalse(detect(jpeg(segment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000".toByteArray() + letters.copyOf(60_000)))))
        assertFalse(
            detect(heicStart + box("mdat", ByteArray(1_000_000) { ' '.code.toByte() } + ":MotionPhoto".toByteArray()), "image/heic"),
        )
    }

    @Test
    fun `a marker with value 0 is not a motion photo`() {
        assertFalse(detect(jpegWithXmp("GCamera:MotionPhoto=\"0\" GCamera:MicroVideo=\"0\"/>")))
    }

    @Test
    fun `other motion photo properties alone are not a marker`() {
        assertFalse(detect(jpegWithXmp("GCamera:MotionPhotoPresentationTimestampUs=\"1\"/>")))
    }

    @Test
    fun `an Ultra HDR JPEG without a motion marker is not a motion photo`() {
        assertFalse(detect(jpeg(xmpSegment(xmp("hdrgm:Version=\"1.0\"/>")), after = jpeg())))
    }

    @Test
    fun `an Ultra HDR JPEG with a motion marker is detected`() {
        assertTrue(detect(jpeg(xmpSegment(xmp("GCamera:MotionPhoto=\"1\" hdrgm:Version=\"1.0\"/>")), after = jpeg())))
    }

    @Test
    fun `an ordinary JPEG is not a motion photo`() {
        assertFalse(detect(jpeg()))
    }

    @Test
    fun `a marker after the image data is not read as XMP`() {
        assertFalse(detect(jpeg(after = "GCamera:MotionPhoto=\"1\"".toByteArray())))
    }

    // Samsung trailer in a JPEG

    @Test
    fun `a Samsung JPEG with a video before its directory is detected without XMP`() {
        assertTrue(detect(jpeg(after = samsungTrailer(video, 0x0a30))))
    }

    @Test
    fun `a Samsung video wins over XMP saying 0`() {
        assertTrue(detect(jpeg(xmpSegment(xmp("GCamera:MotionPhoto=\"0\"/>")), after = samsungTrailer(video, 0x0a30))))
    }

    @Test
    fun `a Samsung trailer with only other blocks is not a motion photo`() {
        assertFalse(detect(jpeg(after = samsungTrailer(ByteArray(500), 0x0a01))))
    }

    @Test
    fun `the auto play and surround shot video blocks are detected`() {
        assertTrue(detect(jpeg(after = samsungTrailer(video, 0x0a33))))
        assertTrue(detect(jpeg(after = samsungTrailer(video, 0x0201))))
    }

    @Test
    fun `a Samsung video pointer of 12 bytes is detected`() {
        assertTrue(detect(jpeg(after = samsungTrailer("mpv2".toByteArray() + ByteArray(8), 0x0a01, 0x0a30))))
    }

    @Test
    fun `a corrupt Samsung directory counts as a motion photo`() {
        val bad = ByteArray(100) + littleEndian(4) { putInt(9000) } + "SEFT".toByteArray()
        assertTrue(detect(jpeg(after = bad)))
        val wrongHeader = "XXXX".toByteArray() + ByteArray(8) + littleEndian(4) { putInt(12) } + "SEFT".toByteArray()
        assertTrue(detect(jpeg(after = wrongHeader)))
    }

    // HEIC, HEIF and AVIF

    @Test
    fun `an ordinary HEIC file is not a motion photo`() {
        assertFalse(detect(heicStart + box("mdat", bigData), "image/heic"))
    }

    @Test
    fun `a video box after more than a megabyte of image data is detected`() {
        assertTrue(detect(heicStart + box("mdat", bigData) + box("mpvd", video), "image/heic"))
    }

    @Test
    fun `an AVIF file with a video box is detected`() {
        assertTrue(detect(heicStart + box("mdat", bigData) + box("mpvd", video), "image/avif"))
    }

    @Test
    fun `a top level moov box is detected`() {
        assertTrue(detect(heicStart + box("moov", ByteArray(50)), "image/heif"))
    }

    @Test
    fun `a large Samsung video in a sefd box is detected`() {
        assertTrue(detect(heicStart + box("mdat", bigData) + box("sefd", samsungTrailer(video, 0x0a30)), "image/heic"))
    }

    @Test
    fun `a sefd box with only other blocks is not a motion photo`() {
        assertFalse(detect(heicStart + box("mdat", bigData) + box("sefd", samsungTrailer(ByteArray(500), 0x0a01)), "image/heic"))
    }

    @Test
    fun `a 64-bit box size is read`() {
        assertFalse(detect(heicStart + largeBox("mdat", ByteArray(5000)), "image/heic"))
        assertTrue(detect(heicStart + largeBox("mdat", ByteArray(5000)) + box("mpvd", video), "image/heic"))
    }

    @Test
    fun `a last box with size 0 runs to the end of the file`() {
        val lastBox = ByteArray(4) + "mdat".toByteArray() + ByteArray(5000)
        assertFalse(detect(heicStart + lastBox, "image/heic"))
    }

    @Test
    fun `a box running past the end of the file counts as a motion photo`() {
        val tooLong = ByteBuffer.allocate(4).putInt(100_000).array() + "mdat".toByteArray() + ByteArray(50)
        assertTrue(detect(heicStart + tooLong, "image/heic"))
        val tooSmall = ByteBuffer.allocate(4).putInt(4).array() + "free".toByteArray()
        assertTrue(detect(heicStart + tooSmall, "image/heic"))
    }

    @Test
    fun `a file with more than 256 boxes counts as a motion photo`() {
        assertTrue(detect(heicStart + (1..300).fold(ByteArray(0)) { all, _ -> all + box("free") }, "image/heic"))
    }

    @Test
    fun `a HEIC file with the XMP marker in its first megabyte is detected`() {
        val withXmp = heicStart + box("mdat", xmp("GCamera:MotionPhoto=\"1\"/>").toByteArray())
        assertTrue(detect(withXmp, "image/heic"))
        assertFalse(detect(heicStart + box("mdat", xmp("GCamera:MotionPhoto=\"0\"/>").toByteArray()), "image/heic"))
    }

    // Other

    @Test
    fun `a PNG is never a motion photo`() {
        assertFalse(detect(xmpSegment(xmp("GCamera:MotionPhoto=\"1\"/>")), "image/png"))
    }

    @Test
    fun `a truncated file is not a motion photo and does not fail`() {
        assertFalse(detect(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), 0xFF.toByte())))
        assertFalse(detect(ByteArray(0)))
        assertFalse(detect(ByteArray(0), "image/heic"))
    }
}
