package app.fotobunker.optimise.photo

import kotlin.math.max
import kotlin.math.roundToInt

data class PixelSize(
    val width: Int,
    val height: Int,
)

/** The size a photo is scaled to: the long side becomes [longSide], never larger than it is; null keeps the size. */
fun targetSize(
    width: Int,
    height: Int,
    longSide: Int?,
): PixelSize {
    val current = max(width, height)
    if (longSide == null || current <= longSide) return PixelSize(width, height)
    val scale = longSide.toDouble() / current
    return PixelSize(
        width = (width * scale).roundToInt().coerceAtLeast(1),
        height = (height * scale).roundToInt().coerceAtLeast(1),
    )
}

/** Files are only ever made smaller: a result that is not smaller than the original is dropped. */
fun resultIsSmaller(
    resultBytes: Long,
    originalBytes: Long,
): Boolean = resultBytes < originalBytes
