package app.fotobunker.api

import app.fotobunker.api.generated.model.Gps
import app.fotobunker.api.generated.model.MediaPage
import app.fotobunker.api.generated.model.PresetList
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.math.BigDecimal

class ContextualSerializersTest {
    private val json = ApiModule.provideJson()

    private fun bitrate(
        min: String,
        max: String,
    ) = """{"minMegabitsPerSecond":$min,"maxMegabitsPerSecond":$max}"""

    private fun preset(
        name: String,
        min: String,
        max: String,
    ) = """{"name":"$name","label":"Label","photoLongSidePixels":null,"photoWebpQuality":80,
        "hdrPhotoJpegQuality":85,"videoHeightPixels":1080,
        "videoBitrate30fps":${bitrate(min, max)},"videoBitrate60fps":${bitrate("8", "10.5")}}"""

    private fun mediaItem(
        id: String,
        gps: String,
    ) = """{"id":"$id","kind":"photo","sha256":"${"a".repeat(64)}","bytes":10,"originalBytes":20,
        "width":4,"height":3,"durationMs":null,"takenAt":"2026-01-02T03:04:05Z","timezone":null,
        "mime":"image/webp","hdr":false,"preset":null,"gps":$gps,
        "createdAt":"2026-01-02T03:04:05Z","deletedAt":null}"""

    @Test
    fun `decodes a presets response with fractional bitrates`() {
        val body = """{"defaultPreset":"balanced","presets":[${preset("balanced", "4", "6.5")}]}"""

        val list = json.decodeFromString<PresetList>(body)

        val range = list.presets.single().videoBitrate30fps
        assertEquals(0, BigDecimal("4").compareTo(range.minMegabitsPerSecond))
        assertEquals(6.5, range.maxMegabitsPerSecond.toDouble(), 0.0)
    }

    @Test
    fun `decodes a media page where one item has a location`() {
        val located = """{"latitude":48.858844,"longitude":-2.294351}"""
        val body =
            """{"items":[${mediaItem("11111111-1111-1111-1111-111111111111", located)},
            ${mediaItem("22222222-2222-2222-2222-222222222222", "null")}],"nextCursor":null}"""

        val page = json.decodeFromString<MediaPage>(body)

        assertEquals(BigDecimal("48.858844"), page.items[0].gps?.latitude)
        assertEquals(BigDecimal("-2.294351"), page.items[0].gps?.longitude)
        assertNull(page.items[1].gps)
        assertNotNull(page.items[1].id)
    }

    @Test
    fun `round-trips a decimal number exactly`() {
        val gps = Gps(latitude = BigDecimal("12.3456789012345678"), longitude = BigDecimal("-0.5"))

        val text = json.encodeToString(gps)

        assertEquals("""{"latitude":12.3456789012345678,"longitude":-0.5}""", text)
        assertEquals(gps, json.decodeFromString<Gps>(text))
    }

    @Test
    fun `rejects a number sent as a string`() {
        assertThrows(SerializationException::class.java) {
            val rejected = json.decodeFromString<Gps>("""{"latitude":"48.8","longitude":2.3}""")
            assertNull(rejected)
        }
    }
}
