package app.fotobunker.optimise.photo

import app.fotobunker.upload.ByteSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream

class MotionPhotoDetectorTest {
    private fun source(bytes: ByteArray) =
        object : ByteSource {
            override val length = bytes.size.toLong()

            override fun open(offset: Long): InputStream = bytes.inputStream().also { it.skip(offset) }
        }

    private fun xmp(description: String) =
        "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"><rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">" +
            "<rdf:Description xmlns:GCamera=\"http://ns.google.com/photos/1.0/camera/\" " +
            "xmlns:Camera=\"http://ns.google.com/photos/1.0/camera/\" $description</rdf:RDF></x:xmpmeta>"

    /** A small JPEG shape: start, an optional XMP segment, a scan with [filler] bytes, [trailer], and the end marker. */
    private fun jpeg(
        xmpPacket: String? = null,
        filler: Int = 100,
        trailer: ByteArray = ByteArray(0),
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        out.write(byteArrayOf(0xFF.toByte(), 0xE0.toByte(), 0, 16) + ByteArray(14)) // an APP0 segment first
        if (xmpPacket != null) {
            val payload = "http://ns.adobe.com/xap/1.0/\u0000$xmpPacket".toByteArray(Charsets.ISO_8859_1)
            val length = payload.size + 2
            out.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), length.toByte()))
            out.write(payload)
        }
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0, 2))
        out.write(ByteArray(filler) { 1 })
        out.write(trailer)
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        return out.toByteArray()
    }

    private fun detect(
        bytes: ByteArray,
        mime: String = "image/jpeg",
    ) = isMotionPhoto(source(bytes), mime)

    @Test
    fun `Google motion photo attribute is detected`() {
        assertTrue(detect(jpeg(xmp("GCamera:MotionPhoto=\"1\" GCamera:MotionPhotoVersion=\"1\"/>"))))
    }

    @Test
    fun `Google micro video attribute is detected`() {
        assertTrue(detect(jpeg(xmp("GCamera:MicroVideo=\"1\" GCamera:MicroVideoVersion=\"1\"/>"))))
    }

    @Test
    fun `Camera namespace attribute is detected`() {
        assertTrue(detect(jpeg(xmp("Camera:MotionPhoto='1'/>"))))
    }

    @Test
    fun `element form is detected`() {
        assertTrue(detect(jpeg(xmp("><GCamera:MotionPhoto>1</GCamera:MotionPhoto></rdf:Description>"))))
    }

    @Test
    fun `a motion photo marker with value 0 is not a motion photo`() {
        assertFalse(detect(jpeg(xmp("GCamera:MotionPhoto=\"0\" GCamera:MicroVideo=\"0\"/>"))))
    }

    @Test
    fun `other motion photo properties alone are not a marker`() {
        assertFalse(detect(jpeg(xmp("GCamera:MotionPhotoPresentationTimestampUs=\"1\"/>"))))
    }

    @Test
    fun `Samsung video block near the end is detected`() {
        val trailer = ByteArray(5000) + "MotionPhoto_Data".toByteArray() + ByteArray(40)
        assertTrue(detect(jpeg(trailer = trailer)))
    }

    @Test
    fun `Samsung marker far from the end is not looked for`() {
        val trailer = "MotionPhoto_Data".toByteArray() + ByteArray(300_000)
        assertFalse(detect(jpeg(trailer = trailer)))
    }

    @Test
    fun `a motion photo with an Ultra HDR gain map is still detected`() {
        val packet = xmp("GCamera:MotionPhoto=\"1\" hdrgm:Version=\"1.0\"/>")
        assertTrue(detect(jpeg(packet, trailer = jpeg())))
    }

    @Test
    fun `an Ultra HDR JPEG without a motion marker is not a motion photo`() {
        assertFalse(detect(jpeg(xmp("hdrgm:Version=\"1.0\"/>"), trailer = jpeg())))
    }

    @Test
    fun `an ordinary JPEG is not a motion photo`() {
        assertFalse(detect(jpeg()))
    }

    @Test
    fun `a marker after the image data is not read as XMP`() {
        val text = "GCamera:MotionPhoto=\"1\"".toByteArray()
        assertFalse(detect(jpeg(trailer = text)))
    }

    @Test
    fun `a HEIC file with the marker in its first megabyte is detected`() {
        val bytes = ByteArray(2000) + xmp("GCamera:MotionPhoto=\"1\"/>").toByteArray() + ByteArray(2000)
        assertTrue(detect(bytes, "image/heic"))
    }

    @Test
    fun `an ordinary HEIC file is not a motion photo`() {
        assertFalse(detect(ByteArray(5000), "image/heic"))
    }

    @Test
    fun `a PNG is never a motion photo`() {
        assertFalse(detect(xmp("GCamera:MotionPhoto=\"1\"/>").toByteArray(), "image/png"))
    }

    @Test
    fun `a truncated file is not a motion photo and does not fail`() {
        assertFalse(detect(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte(), 0xFF.toByte())))
        assertFalse(detect(ByteArray(0)))
    }
}
