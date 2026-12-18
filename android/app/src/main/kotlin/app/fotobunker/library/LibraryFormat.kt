package app.fotobunker.library

import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** `1:05` or `1:02:03`, for the badge on a video tile. */
fun formatDuration(millis: Long): String {
    val totalSeconds = (millis / 1_000).coerceAtLeast(0)
    val hours = totalSeconds / 3_600
    val minutes = totalSeconds % 3_600 / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(Locale.ROOT, hours, minutes, seconds) else "%d:%02d".format(Locale.ROOT, minutes, seconds)
}

/** "March 2025", in the person's language. */
fun formatMonth(
    month: YearMonth,
    locale: Locale,
): String = month.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale)).replaceFirstChar { it.titlecase(locale) }

/** The photo's date on its own clock, written out for a screen reader. */
fun formatTakenDate(
    item: TimelineItem,
    phoneZone: java.time.ZoneId,
    locale: Locale,
): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale).format(item.takenAt.atZone(zoneOf(item.timezone, phoneZone)))
