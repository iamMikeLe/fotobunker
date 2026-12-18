package app.fotobunker.library

import java.time.DateTimeException
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/** One photo or video in the timeline, with what the grid needs. */
data class TimelineItem(
    val id: String,
    val isVideo: Boolean,
    /** A real instant; the month and day it falls in depend on [timezone]. */
    val takenAt: Instant,
    /** IANA name of the zone the photo was taken in, when the phone recorded one. */
    val timezone: String?,
    val durationMillis: Long?,
    /** What the viewer's info panel shows; the grid does not need them. */
    val width: Int = 0,
    val height: Int = 0,
    /** Size on the server, and of the original before it was shrunk. */
    val bytes: Long = 0,
    val originalBytes: Long = 0,
    /** The server's name of the preset the file was shrunk with; null when it was uploaded unchanged. */
    val preset: String? = null,
    val hdr: Boolean = false,
)

/** A month label between groups of tiles. */
data class MonthHeader(
    val month: YearMonth,
    /** The photo right after the header. A month can come back later in the list, so the month alone is not a unique key. */
    val firstItemId: String,
)

/** The zone the photo was taken in; the phone's own zone when none was recorded or the name is unknown. */
fun zoneOf(
    timezone: String?,
    phoneZone: ZoneId,
): ZoneId =
    try {
        timezone?.let(ZoneId::of) ?: phoneZone
    } catch (_: DateTimeException) {
        phoneZone
    }

/** The month a photo belongs to by its own clock, so a shot just after midnight on the 1st is in the new month. */
fun monthOf(
    item: TimelineItem,
    phoneZone: ZoneId,
): YearMonth = YearMonth.from(item.takenAt.atZone(zoneOf(item.timezone, phoneZone)))

/** The header to put between [before] and [after] (the list start when [before] is null), or null when none is needed. */
fun monthHeaderBetween(
    before: TimelineItem?,
    after: TimelineItem?,
    phoneZone: ZoneId,
): MonthHeader? {
    if (after == null) return null
    val month = monthOf(after, phoneZone)
    return if (before == null || monthOf(before, phoneZone) != month) MonthHeader(month, after.id) else null
}
