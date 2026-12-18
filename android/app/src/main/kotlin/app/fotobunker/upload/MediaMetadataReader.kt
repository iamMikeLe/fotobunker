package app.fotobunker.upload

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.IOException
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * Reads when, where and how big a file is. The time is a real instant: EXIF with its offset, EXIF local time in this
 * phone's zone, a video's own creation time, the media database's `DATE_TAKEN` (the photo picker's is unreliable, so it
 * comes after the file's own metadata), then the file's modified time.
 */
class MediaMetadataReader(
    private val context: Context,
    private val deviceZone: () -> ZoneId = ZoneId::systemDefault,
) {
    fun read(
        uri: Uri,
        kind: MediaKind,
    ): MediaDetails =
        try {
            if (kind == MediaKind.PHOTO) readPhoto(uri) else readVideo(uri)
        } catch (error: IOException) {
            throw SourceUnavailableException("The file cannot be read", error)
        } catch (error: RuntimeException) {
            // MediaMetadataRetriever and the decoders signal a broken or unreadable file with runtime exceptions
            // (and a lost grant is a SecurityException): the file fails, the queue goes on.
            throw SourceUnavailableException("The file cannot be read", error)
        }

    private fun readPhoto(uri: Uri): MediaDetails {
        val resolver = context.contentResolver
        val exif = (resolver.openInputStream(uri) ?: throw IOException("Cannot open $uri")).use { ExifInterface(it) }
        var width = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
        var height = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
        if (width == 0 || height == 0) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            width = bounds.outWidth
            height = bounds.outHeight
        }
        if (exif.rotationDegrees % HALF_TURN != 0) width = height.also { height = width }
        val local = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
        val offset = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)
        val taken = takenAtOf(local, offset, mediaStoreDateTaken(uri), fallbackMillis(uri), deviceZone())
        val position = exif.latLong
        return MediaDetails(
            takenAt = taken.instant,
            timezone = taken.timezone,
            width = width,
            height = height,
            latitude = position?.get(0),
            longitude = position?.get(1),
        )
    }

    private fun readVideo(uri: Uri): MediaDetails {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)

            fun number(key: Int) = retriever.extractMetadata(key)?.toLongOrNull()
            var width = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: 0
            var height = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 0
            if ((number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) ?: 0L) % HALF_TURN != 0L) width = height.also { height = width }
            val created = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.let(::parseRetrieverDate)
            val taken = takenAtOf(null, null, created?.toEpochMilli() ?: mediaStoreDateTaken(uri), fallbackMillis(uri), deviceZone())
            val position = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)?.let(::parseIso6709)
            return MediaDetails(
                takenAt = taken.instant,
                timezone = taken.timezone,
                width = width,
                height = height,
                durationMillis = number(MediaMetadataRetriever.METADATA_KEY_DURATION),
                hdr = isHdr(retriever),
                latitude = position?.first,
                longitude = position?.second,
            )
        } finally {
            retriever.release()
        }
    }

    private fun isHdr(retriever: MediaMetadataRetriever): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val transfer = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER)?.toIntOrNull()
        return transfer == COLOR_TRANSFER_ST2084 || transfer == COLOR_TRANSFER_HLG
    }

    private fun mediaStoreDateTaken(uri: Uri): Long? =
        try {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATE_TAKEN), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0).takeIf { it > 0 } else null
            }
        } catch (error: IllegalArgumentException) {
            null // a provider without that column, such as the photo picker's
        } catch (error: SecurityException) {
            null
        }

    // The last resort when a file says nothing about when it was taken: when it was last changed.
    private fun fallbackMillis(uri: Uri): Long =
        try {
            context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATE_MODIFIED), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) * MILLIS_PER_SECOND else null
            }
        } catch (error: IllegalArgumentException) {
            null
        } catch (error: SecurityException) {
            null
        } ?: System.currentTimeMillis()

    private companion object {
        const val HALF_TURN = 180
        const val MILLIS_PER_SECOND = 1000L
        const val COLOR_TRANSFER_ST2084 = 6
        const val COLOR_TRANSFER_HLG = 7
    }
}

/** When a file was taken: the instant, and the zone name when it can be told. */
data class TakenAt(
    val instant: Instant,
    val timezone: String?,
)

private val EXIF_TIME = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")
private val RETRIEVER_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss[.SSS]'Z'")

/**
 * Picks the best real instant, in the order the reader's comment gives. The zone is this phone's zone name when the EXIF
 * offset matches it, else the offset itself (`+02:00`), which the server accepts as a zone.
 */
fun takenAtOf(
    exifLocal: String?,
    exifOffset: String?,
    knownInstantMillis: Long?,
    fallbackMillis: Long,
    deviceZone: ZoneId,
): TakenAt {
    val local =
        exifLocal?.let {
            try {
                LocalDateTime.parse(it.trim(), EXIF_TIME)
            } catch (error: DateTimeParseException) {
                null
            }
        }
    val offset = exifOffset?.let { parseOffset(it) }
    if (local != null && offset != null) {
        val instant = local.toInstant(offset)
        return TakenAt(instant, deviceZone.id.takeIf { deviceZone.rules.getOffset(instant) == offset } ?: offset.id)
    }
    if (local != null) return TakenAt(local.atZone(deviceZone).toInstant(), deviceZone.id)
    if (knownInstantMillis != null) return TakenAt(Instant.ofEpochMilli(knownInstantMillis), deviceZone.id)
    return TakenAt(Instant.ofEpochMilli(fallbackMillis), null)
}

private fun parseOffset(text: String): ZoneOffset? =
    try {
        ZoneOffset.of(text.trim())
    } catch (error: DateTimeException) {
        null
    }

private fun parseRetrieverDate(text: String): Instant? =
    try {
        OffsetDateTime.of(LocalDateTime.parse(text.trim(), RETRIEVER_TIME), ZoneOffset.UTC).toInstant()
    } catch (error: DateTimeParseException) {
        null
    }

// "+47.3769+008.5417/" (ISO 6709), as videos store their position.
private val ISO_6709 = Regex("""([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)""")

private fun parseIso6709(text: String): Pair<Double, Double>? {
    val match = ISO_6709.find(text) ?: return null
    val latitude = match.groupValues[1].toDoubleOrNull()
    val longitude = match.groupValues[2].toDoubleOrNull()
    return if (latitude != null && longitude != null) latitude to longitude else null
}
