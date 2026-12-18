package app.fotobunker.viewer

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

const val DOUBLE_TAP_SCALE = 2.5f
private const val MAX_SCALE = 5f

/** How far a picture is zoomed and moved. The picture is scaled about the middle of the view, then moved by the offset. */
data class ZoomTransform(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
) {
    val isZoomed: Boolean get() = scale > 1f
}

/** The view and the picture's size inside it, which decide how far the picture can be dragged. */
data class ZoomLimits(
    val viewWidth: Float,
    val viewHeight: Float,
    /** The picture's size at scale 1: it fits inside the view with its own proportions. */
    val contentWidth: Float,
    val contentHeight: Float,
    val maxScale: Float = MAX_SCALE,
) {
    companion object {
        fun forImage(
            viewWidth: Float,
            viewHeight: Float,
            imageWidth: Int,
            imageHeight: Int,
        ): ZoomLimits {
            if (imageWidth <= 0 || imageHeight <= 0) return ZoomLimits(viewWidth, viewHeight, viewWidth, viewHeight)
            val fit = min(viewWidth / imageWidth, viewHeight / imageHeight)
            return ZoomLimits(viewWidth, viewHeight, imageWidth * fit, imageHeight * fit)
        }
    }
}

/** Applies one pinch and drag step: [zoom] is the factor since the last step, the centroid is in view coordinates. */
fun ZoomTransform.transformedBy(
    limits: ZoomLimits,
    zoom: Float,
    centroidX: Float,
    centroidY: Float,
    panX: Float,
    panY: Float,
): ZoomTransform {
    val newScale = (scale * zoom).coerceIn(1f, limits.maxScale)
    if (newScale == 1f) return ZoomTransform()
    val ratio = newScale / scale
    // Keeps the point under the fingers where it is: the offset follows the centroid, measured from the view's middle.
    val fromMiddleX = centroidX - limits.viewWidth / 2
    val fromMiddleY = centroidY - limits.viewHeight / 2
    return ZoomTransform(
        newScale,
        (fromMiddleX - ratio * (fromMiddleX - offsetX) + panX).clampTo(limits.reachX(newScale)),
        (fromMiddleY - ratio * (fromMiddleY - offsetY) + panY).clampTo(limits.reachY(newScale)),
    )
}

/** A double tap zooms in on the tapped point, or back out when already zoomed. */
fun ZoomTransform.toggledAt(
    limits: ZoomLimits,
    tapX: Float,
    tapY: Float,
): ZoomTransform = if (isZoomed) ZoomTransform() else transformedBy(limits, min(DOUBLE_TAP_SCALE, limits.maxScale), tapX, tapY, 0f, 0f)

private fun ZoomLimits.reachX(scale: Float) = max(0f, (contentWidth * scale - viewWidth) / 2)

private fun ZoomLimits.reachY(scale: Float) = max(0f, (contentHeight * scale - viewHeight) / 2)

private fun Float.clampTo(reach: Float) = if (abs(this) > reach) reach * if (this < 0) -1 else 1 else this
