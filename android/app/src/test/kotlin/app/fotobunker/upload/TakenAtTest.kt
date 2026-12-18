package app.fotobunker.upload

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class TakenAtTest {
    private val zurich = ZoneId.of("Europe/Zurich")

    @Test
    fun `the media database time is already an instant`() {
        val taken = takenAtOf(1_765_549_800_000, "2025:12:12 14:00:00", null, 0, zurich)
        assertEquals(Instant.ofEpochMilli(1_765_549_800_000), taken.instant)
        assertEquals("Europe/Zurich", taken.timezone)
    }

    @Test
    fun `exif local time with an offset is converted to the real instant`() {
        val taken = takenAtOf(null, "2026:06:15 10:30:00", "+02:00", 0, zurich)
        assertEquals(Instant.parse("2026-06-15T08:30:00Z"), taken.instant)
        assertEquals("Europe/Zurich", taken.timezone)
    }

    @Test
    fun `a photo taken in another zone keeps its instant but not a zone name`() {
        val taken = takenAtOf(null, "2026:06:15 10:30:00", "-07:00", 0, zurich)
        assertEquals(Instant.parse("2026-06-15T17:30:00Z"), taken.instant)
        assertNull(taken.timezone)
    }

    @Test
    fun `exif time without an offset is read in the phone's zone, not as UTC`() {
        val taken = takenAtOf(null, "2026:12:12 14:10:00", null, 0, zurich)
        assertEquals(Instant.parse("2026-12-12T13:10:00Z"), taken.instant)
    }

    @Test
    fun `a file that says nothing falls back to its own time`() {
        val taken = takenAtOf(null, "not a date", "nonsense", 1_000, zurich)
        assertEquals(Instant.ofEpochMilli(1_000), taken.instant)
        assertNull(taken.timezone)
    }
}
