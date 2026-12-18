package app.fotobunker.viewer

import app.fotobunker.library.TimelineItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

class ViewerInfoTest {
    private val phone = ZoneId.of("Europe/Zurich")

    private fun item(
        takenAt: String = "2026-12-12T13:32:00Z",
        timezone: String? = "Europe/Paris",
        bytes: Long = 205_000_000,
        originalBytes: Long = 680_000_000,
        preset: String? = "space_saver",
        isVideo: Boolean = false,
        durationMillis: Long? = null,
    ) = TimelineItem(
        id = "a",
        isVideo = isVideo,
        takenAt = Instant.parse(takenAt),
        timezone = timezone,
        durationMillis = durationMillis,
        width = 4032,
        height = 3024,
        bytes = bytes,
        originalBytes = originalBytes,
        preset = preset,
        hdr = true,
    )

    @Test
    fun `sizes use one decimal and the unit that fits`() {
        assertEquals("0 B", formatByteSize(0, Locale.UK))
        assertEquals("999 B", formatByteSize(999, Locale.UK))
        assertEquals("1.5 kB", formatByteSize(1_500, Locale.UK))
        assertEquals("205.0 MB", formatByteSize(205_000_000, Locale.UK))
        assertEquals("1.2 GB", formatByteSize(1_234_000_000, Locale.UK))
        assertEquals("1,5 kB", formatByteSize(1_500, Locale.GERMANY))
    }

    @Test
    fun `percentage saved is rounded and only given when the file got smaller`() {
        assertEquals(70, percentSaved(bytes = 205_000_000, originalBytes = 680_000_000))
        assertEquals(50, percentSaved(bytes = 1, originalBytes = 2))
        assertNull(percentSaved(bytes = 10, originalBytes = 10))
        assertNull(percentSaved(bytes = 11, originalBytes = 10))
        assertNull(percentSaved(bytes = 5, originalBytes = 0))
    }

    @Test
    fun `a photo is dated on its own clock, not the phone's`() {
        // 23:30 UTC on 31 Dec is already 1 January in Zurich (UTC+1) and Tokyo, but still 31 Dec in New York.
        val taken = item(takenAt = "2026-12-31T23:30:00Z", timezone = "America/New_York")
        val info = viewerInfo(taken, phone, Locale.UK)
        assertEquals("Thursday, 31 December 2026", info.date)
        assertEquals("18:30", info.time)
    }

    @Test
    fun `a region zone shows its name and offset at that moment`() {
        val summer = viewerInfo(item(takenAt = "2026-06-15T08:30:00Z", timezone = "Europe/Paris"), phone, Locale.UK)
        assertEquals("Europe/Paris (UTC+02:00)", summer.zone)
        assertEquals("UTC+02:00", summer.offset)
        val winter = viewerInfo(item(takenAt = "2026-12-15T08:30:00Z", timezone = "Europe/Paris"), phone, Locale.UK)
        assertEquals("Europe/Paris (UTC+01:00)", winter.zone)
    }

    @Test
    fun `a fixed offset is the time zone and shifts the clock`() {
        val info = viewerInfo(item(takenAt = "2026-06-15T08:30:00Z", timezone = "-05:30"), phone, Locale.UK)
        assertEquals("UTC-05:30", info.zone)
        assertEquals("UTC-05:30", info.offset)
        assertEquals("03:00", info.time)
        assertEquals("UTC", viewerInfo(item(timezone = "Z"), phone, Locale.UK).zone)
    }

    @Test
    fun `no recorded zone falls back to the phone's zone and says so`() {
        val info = viewerInfo(item(takenAt = "2026-12-12T13:32:00Z", timezone = null), phone, Locale.UK)
        assertEquals("14:32", info.time)
        assertEquals("Europe/Zurich (UTC+01:00)", info.zone)
        assertEquals(false, info.zoneRecorded)
    }

    @Test
    fun `an unknown zone name falls back to the phone's zone`() {
        val info = viewerInfo(item(timezone = "Mars/Base"), phone, Locale.UK)
        assertEquals("14:32", info.time)
        assertEquals(false, info.zoneRecorded)
    }

    @Test
    fun `size, original size and saved percentage come together`() {
        val info = viewerInfo(item(), phone, Locale.UK)
        assertEquals("4032 × 3024", info.resolution)
        assertEquals("205.0 MB", info.size)
        assertEquals("680.0 MB", info.originalSize)
        assertEquals(70, info.savedPercent)
        assertEquals("Space saver", info.preset)
        assertEquals(true, info.hdr)
    }

    @Test
    fun `a file uploaded unchanged has no preset and nothing saved`() {
        val info = viewerInfo(item(bytes = 5_000, originalBytes = 5_000, preset = null), phone, Locale.UK)
        assertNull(info.preset)
        assertNull(info.savedPercent)
    }

    @Test
    fun `a video shows its length`() {
        val info = viewerInfo(item(isVideo = true, durationMillis = 135_000), phone, Locale.UK)
        assertEquals("2:15", info.duration)
        assertNull(viewerInfo(item(), phone, Locale.UK).duration)
    }
}
