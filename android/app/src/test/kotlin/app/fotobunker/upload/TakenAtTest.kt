package app.fotobunker.upload

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class TakenAtTest {
    private val zurich = ZoneId.of("Europe/Zurich")

    @Test
    fun `a time the file or the media database knows is already an instant`() {
        val taken = takenAtOf(null, null, 1_765_549_800_000, 0, zurich)
        assertEquals(Instant.ofEpochMilli(1_765_549_800_000), taken.instant)
        assertEquals("Europe/Zurich", taken.timezone)
    }

    @Test
    fun `exif local time with an offset is converted to the real instant`() {
        val taken = takenAtOf("2026:06:15 10:30:00", "+02:00", null, 0, zurich)
        assertEquals(Instant.parse("2026-06-15T08:30:00Z"), taken.instant)
        assertEquals("Europe/Zurich", taken.timezone)
    }

    @Test
    fun `a photo taken in another zone keeps its instant and sends the offset as its zone`() {
        val taken = takenAtOf("2026:06:15 10:30:00", "-07:00", null, 0, zurich)
        assertEquals(Instant.parse("2026-06-15T17:30:00Z"), taken.instant)
        assertEquals("-07:00", taken.timezone)
    }

    @Test
    fun `an offset of zero is sent as Z`() {
        val taken = takenAtOf("2026:06:15 10:30:00", "+00:00", null, 0, zurich)
        assertEquals("Z", taken.timezone)
    }

    @Test
    fun `exif time without an offset is read in the phone's zone, ahead of the media database`() {
        val taken = takenAtOf("2026:12:12 14:10:00", null, 999, 0, zurich)
        assertEquals(Instant.parse("2026-12-12T13:10:00Z"), taken.instant)
    }

    @Test
    fun `a file that says nothing falls back to its own time`() {
        val taken = takenAtOf("not a date", "nonsense", null, 1_000, zurich)
        assertEquals(Instant.ofEpochMilli(1_000), taken.instant)
        assertNull(taken.timezone)
    }
}
