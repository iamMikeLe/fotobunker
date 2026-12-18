package app.fotobunker.optimise.video

import app.fotobunker.optimise.OptimisePreset
import kotlin.math.min
import kotlin.math.roundToInt

/** The size (as the video is shown, upright) and the average bitrate in bits per second of an optimised video. */
data class VideoTarget(
    val width: Int,
    val height: Int,
    val bitrate: Int,
)

/**
 * What a video is encoded to. [width] and [height] are the upright size (rotation already applied). The preset's height
 * applies to the short side, so 1440p is 2560 x 1440 in landscape and 1440 x 2560 in portrait. A video is never scaled
 * up, and both sides are made even because HEVC encoders need that.
 *
 * The bitrate comes from the preset's range for the frame rate (from 45 fps up, the 60 fps range). Inside a range it
 * follows the picture size: the preset's full size (16:9 at the preset's height) gets the top of the range, and a
 * smaller picture gets less, in proportion to its pixels.
 */
fun videoTarget(
    width: Int,
    height: Int,
    frameRate: Float,
    preset: OptimisePreset,
): VideoTarget {
    val shortSide = min(width, height)
    val presetHeight = preset.videoHeightPixels
    val scaled = shortSide > presetHeight
    val factor = if (scaled) presetHeight.toDouble() / shortSide else 1.0
    val outWidth = even(if (scaled && width == shortSide) presetHeight else (width * factor).roundToInt())
    val outHeight = even(if (scaled && height == shortSide) presetHeight else (height * factor).roundToInt())
    val range = if (frameRate >= HIGH_FRAME_RATE) preset.videoBitrate60fps else preset.videoBitrate30fps
    val fullPixels = presetHeight.toDouble() * presetHeight * 16 / 9
    val fraction = min(1.0, outWidth.toDouble() * outHeight / fullPixels)
    val megabits = range.min + (range.max - range.min) * fraction
    return VideoTarget(outWidth, outHeight, (megabits * MEGA).roundToInt())
}

private fun even(value: Int): Int = (value / 2 * 2).coerceAtLeast(2)

private const val HIGH_FRAME_RATE = 45f
private const val MEGA = 1_000_000
