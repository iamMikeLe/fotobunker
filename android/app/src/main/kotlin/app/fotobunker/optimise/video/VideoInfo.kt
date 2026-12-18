package app.fotobunker.optimise.video

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.File
import java.io.IOException

/** What the optimiser needs to know about a video's picture. [width] and [height] are upright (rotation applied). */
data class VideoInfo(
    val width: Int,
    val height: Int,
    val frameRate: Float,
    val colorTransfer: Int?,
    /** The `com.android.capture.fps` the camera wrote; null when absent. Many normal videos carry it at the playback rate. */
    val captureFrameRate: Float? = null,
) {
    /**
     * Slow motion is above 65 fps, or captured faster than it plays (more than 10% above [frameRate]); it is left
     * alone because a re-encode drops its speed data. A capture rate equal to the playback rate is a normal video.
     */
    val isSlowMotion: Boolean
        get() = frameRate > SLOW_MOTION_FRAME_RATE || (captureFrameRate != null && captureFrameRate > frameRate * CAPTURE_MARGIN)

    /** HDR is PQ (HDR10) or HLG. */
    val isHdr: Boolean get() = colorTransfer == MediaFormat.COLOR_TRANSFER_ST2084 || colorTransfer == MediaFormat.COLOR_TRANSFER_HLG
}

/** Reads the first video track of [file]; null when there is none or it cannot be read. */
fun probeVideo(file: File): VideoInfo? = probeVideo({ it.setDataSource(file.path) }, { it.setDataSource(file.path) })

/** The same for a content [uri], so a video is read where it lies and needs no copy. */
fun probeVideo(
    context: Context,
    uri: Uri,
): VideoInfo? = probeVideo({ it.setDataSource(context, uri, null) }, { it.setDataSource(context, uri) })

private fun probeVideo(
    open: (MediaExtractor) -> Unit,
    openForRetriever: (MediaMetadataRetriever) -> Unit,
): VideoInfo? {
    val extractor = MediaExtractor()
    try {
        open(extractor)
        val format =
            (0 until extractor.trackCount)
                .map { extractor.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?: return null
        val width = format.getInteger(MediaFormat.KEY_WIDTH)
        val height = format.getInteger(MediaFormat.KEY_HEIGHT)
        val turned = format.optionalInt(MediaFormat.KEY_ROTATION)?.let { it % 180 != 0 } ?: false
        return VideoInfo(
            width = if (turned) height else width,
            height = if (turned) width else height,
            frameRate = format.optionalFloat(MediaFormat.KEY_FRAME_RATE) ?: averageFrameRate(openForRetriever) ?: DEFAULT_FRAME_RATE,
            colorTransfer = format.optionalInt(MediaFormat.KEY_COLOR_TRANSFER),
            captureFrameRate = captureFrameRate(openForRetriever),
        )
    } catch (error: IOException) {
        return null
    } catch (error: RuntimeException) {
        return null // MediaExtractor reports a file it cannot read as an IllegalArgumentException or similar
    } finally {
        extractor.release()
    }
}

private fun MediaFormat.optionalInt(key: String): Int? = if (containsKey(key)) getInteger(key) else null

// KEY_FRAME_RATE is an integer in some files and a float in others.
private fun MediaFormat.optionalFloat(key: String): Float? =
    when {
        !containsKey(key) -> null
        else ->
            try {
                getFloat(key)
            } catch (error: ClassCastException) {
                getInteger(key).toFloat()
            }
    }

private fun averageFrameRate(open: (MediaMetadataRetriever) -> Unit): Float? {
    val retriever = MediaMetadataRetriever()
    return try {
        open(retriever)
        val frames = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull()
        val millis = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        if (frames != null && millis != null && millis > 0) frames * 1000f / millis else null
    } catch (error: RuntimeException) {
        null
    } finally {
        retriever.release()
    }
}

private fun captureFrameRate(open: (MediaMetadataRetriever) -> Unit): Float? {
    val retriever = MediaMetadataRetriever()
    return try {
        open(retriever)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()
    } catch (error: RuntimeException) {
        null
    } finally {
        retriever.release()
    }
}

private const val DEFAULT_FRAME_RATE = 30f
private const val SLOW_MOTION_FRAME_RATE = 65f
private const val CAPTURE_MARGIN = 1.1f
