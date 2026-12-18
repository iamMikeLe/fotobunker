package app.fotobunker.optimise

import kotlinx.serialization.Serializable

/** A video bitrate in megabits per second; [min] equals [max] when the preset names one value. */
@Serializable
data class BitrateRange(
    val min: Double,
    val max: Double,
)

/** How hard a preset shrinks a file; the values come from the server's `/presets` (see `docs/decisions.md`). */
@Serializable
data class OptimisePreset(
    /** The server's name for it: `space_saver`, `balanced` or `high_quality`. */
    val name: String,
    /** Null keeps the full size. */
    val photoLongSidePixels: Int?,
    val photoWebpQuality: Int,
    /** The JPEG quality of an Ultra HDR photo (Android 14 and later). */
    val hdrPhotoJpegQuality: Int,
    val videoHeightPixels: Int,
    val videoBitrate30fps: BitrateRange,
    val videoBitrate60fps: BitrateRange,
)

/** The quality table of `docs/decisions.md`, used when the phone has never reached the server. */
object BuiltInPresets {
    const val DEFAULT_NAME = "balanced"

    val spaceSaver =
        OptimisePreset("space_saver", 2560, 85, 85, 1080, BitrateRange(6.0, 8.0), BitrateRange(6.0, 8.0))
    val balanced =
        OptimisePreset(DEFAULT_NAME, 4000, 90, 90, 1440, BitrateRange(12.0, 12.0), BitrateRange(18.0, 18.0))
    val highQuality =
        OptimisePreset("high_quality", null, 92, 92, 2160, BitrateRange(25.0, 30.0), BitrateRange(25.0, 30.0))

    val all = listOf(spaceSaver, balanced, highQuality)

    fun named(name: String): OptimisePreset? = all.firstOrNull { it.name == name }
}
