package app.fotobunker.library

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

class LibraryFormatTest {
    @Test
    fun `durations show minutes and seconds, with hours only when needed`() {
        assertEquals("0:07", formatDuration(7_400))
        assertEquals("1:15", formatDuration(75_000))
        assertEquals("1:02:03", formatDuration(3_723_000))
    }

    @Test
    fun `the date is written on the photo's own clock`() {
        val item = TimelineItem("a", false, Instant.parse("2025-03-31T11:30:00Z"), "Pacific/Auckland", null)

        assertEquals("April 1, 2025", formatTakenDate(item, ZoneId.of("Europe/Berlin"), Locale.US))
    }

    @Test
    fun `the month label starts with a capital letter`() {
        assertEquals("March 2025", formatMonth(YearMonth.of(2025, 3), Locale.US))
    }
}
