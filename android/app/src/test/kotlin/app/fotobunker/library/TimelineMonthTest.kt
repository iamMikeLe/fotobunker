package app.fotobunker.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

class TimelineMonthTest {
    private val phone = ZoneId.of("Europe/Berlin")

    private fun item(
        takenAt: String,
        timezone: String?,
    ) = TimelineItem("id-$takenAt", isVideo = false, Instant.parse(takenAt), timezone, durationMillis = null)

    @Test
    fun `a photo just after midnight on the 1st in Auckland belongs to that month, not the UTC one`() {
        // 2025-03-31T11:30Z is 2025-04-01 00:30 in Auckland (UTC+13 in daylight time).
        val photo = item("2025-03-31T11:30:00Z", "Pacific/Auckland")

        assertEquals(YearMonth.of(2025, 4), monthOf(photo, phone))
    }

    @Test
    fun `a photo just before midnight on the 1st in Los Angeles stays in the earlier month`() {
        // 2025-05-01T06:30Z is 2025-04-30 23:30 in Los Angeles (UTC-7).
        val photo = item("2025-05-01T06:30:00Z", "America/Los_Angeles")

        assertEquals(YearMonth.of(2025, 4), monthOf(photo, phone))
    }

    @Test
    fun `without a time zone, or with an unknown one, the phone zone is used`() {
        // 2025-04-30T22:30Z is 2025-05-01 00:30 in Berlin.
        assertEquals(YearMonth.of(2025, 5), monthOf(item("2025-04-30T22:30:00Z", null), phone))
        assertEquals(YearMonth.of(2025, 5), monthOf(item("2025-04-30T22:30:00Z", "Not/AZone"), phone))
    }

    @Test
    fun `a header goes before the first item and where the month changes, in each photo's own zone`() {
        val march = item("2025-03-31T11:30:00Z", "America/Los_Angeles")
        val alsoMarch = item("2025-03-15T10:00:00Z", null)
        val february = item("2025-02-10T10:00:00Z", null)

        assertEquals(YearMonth.of(2025, 3), monthHeaderBetween(null, march, phone)?.month)
        assertNull(monthHeaderBetween(march, alsoMarch, phone))
        assertEquals(YearMonth.of(2025, 2), monthHeaderBetween(alsoMarch, february, phone)?.month)
        assertNull(monthHeaderBetween(february, null, phone))
    }

    @Test
    fun `a month that comes back after another one gets its own header key`() {
        // Newest first by instant, but grouped by each photo's own clock: March, April, March again.
        val first = item("2025-03-31T12:00:00Z", null)
        val second = item("2025-03-31T11:30:00Z", "Pacific/Auckland")
        val third = item("2025-03-31T10:00:00Z", null)

        val headers =
            listOfNotNull(
                monthHeaderBetween(null, first, phone),
                monthHeaderBetween(first, second, phone),
                monthHeaderBetween(second, third, phone),
            ).map { TimelineRow.Header(it) }

        assertEquals(listOf(YearMonth.of(2025, 3), YearMonth.of(2025, 4), YearMonth.of(2025, 3)), headers.map { it.header.month })
        assertEquals(3, headers.map { it.key }.toSet().size)
    }
}
