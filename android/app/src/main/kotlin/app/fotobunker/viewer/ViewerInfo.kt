package app.fotobunker.viewer

import app.fotobunker.library.TimelineItem
import app.fotobunker.library.formatDuration
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** What the viewer's top bar and info panel show about one item, already written out for the person's language. */
data class ViewerInfo(
    val date: String,
    val time: String,
    /** `Europe/Paris (UTC+02:00)`, or `UTC+02:00` for a fixed offset. */
    val zone: String,
    /** `UTC+02:00`, short enough for the title bar. */
    val offset: String,
    /** False when the phone did not record a zone, so the clock shown is the phone's own. */
    val zoneRecorded: Boolean,
    val resolution: String,
    val size: String,
    val originalSize: String,
    /** Null when the file is not smaller than the original. */
    val savedPercent: Int?,
    val preset: String?,
    val hdr: Boolean,
    /** Videos only. */
    val duration: String?,
)

fun viewerInfo(
    item: TimelineItem,
    phoneZone: ZoneId,
    locale: Locale,
): ViewerInfo {
    val recorded = recordedZone(item.timezone)
    val zone = recorded ?: phoneZone
    val local = item.takenAt.atZone(zone)
    return ViewerInfo(
        date = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale).format(local),
        time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(local),
        zone = zoneLabel(zone, item.takenAt),
        offset = offsetLabel(zone, item.takenAt),
        zoneRecorded = recorded != null,
        resolution = "${item.width} × ${item.height}",
        size = formatByteSize(item.bytes, locale),
        originalSize = formatByteSize(item.originalBytes, locale),
        savedPercent = percentSaved(item.bytes, item.originalBytes),
        preset = item.preset?.let(::presetLabel),
        hdr = item.hdr,
        duration = item.durationMillis?.takeIf { item.isVideo }?.let(::formatDuration),
    )
}

private fun recordedZone(timezone: String?): ZoneId? =
    try {
        timezone?.let(ZoneId::of)
    } catch (_: DateTimeException) {
        null
    }

private fun zoneLabel(
    zone: ZoneId,
    at: Instant,
): String {
    val offsetText = offsetLabel(zone, at)
    return if (zone is ZoneOffset) offsetText else "${zone.id} ($offsetText)"
}

private fun offsetLabel(
    zone: ZoneId,
    at: Instant,
): String {
    val offset = zone.rules.getOffset(at)
    return if (offset == ZoneOffset.UTC) "UTC" else "UTC$offset"
}

private fun presetLabel(name: String): String = name.replace('_', ' ').replaceFirstChar { it.titlecase(Locale.ROOT) }

private val SIZE_UNITS = listOf("B", "kB", "MB", "GB", "TB")

/** `1.5 kB`, `205.0 MB`: decimal units, one decimal from kilobytes up, in the person's number format. */
fun formatByteSize(
    bytes: Long,
    locale: Locale,
): String {
    var value = bytes.coerceAtLeast(0).toDouble()
    var unit = 0
    while (value >= 1_000 && unit < SIZE_UNITS.lastIndex) {
        value /= 1_000
        unit += 1
    }
    return if (unit == 0) "${value.toLong()} B" else "%.1f %s".format(locale, value, SIZE_UNITS[unit])
}

/** How much smaller the stored file is than the original, in whole percent; null when it is not smaller. */
fun percentSaved(
    bytes: Long,
    originalBytes: Long,
): Int? {
    if (originalBytes <= 0 || bytes >= originalBytes) return null
    return Math.round((originalBytes - bytes) * 100.0 / originalBytes).toInt()
}
