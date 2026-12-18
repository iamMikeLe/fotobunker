package app.fotobunker.viewer

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged

/**
 * Pinch, drag and double-tap zoom on [transform]. One finger on a picture that is not zoomed is left alone, so the
 * pager still swipes to the next item; two fingers, or one on a zoomed picture, are taken.
 */
fun Modifier.zoomable(
    transform: MutableState<ZoomTransform>,
    limits: () -> ZoomLimits,
): Modifier =
    pointerInput(Unit) {
        detectTapGestures(onDoubleTap = { tap -> transform.value = transform.value.toggledAt(limits(), tap.x, tap.y) })
    }.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            do {
                val event = awaitPointerEvent()
                val taken = event.changes.any { it.isConsumed }
                if (!taken && (event.changes.count { it.pressed } > 1 || transform.value.isZoomed)) {
                    applyGesture(event, transform, limits())
                }
            } while (!taken && event.changes.any { it.pressed })
        }
    }

private fun applyGesture(
    event: PointerEvent,
    transform: MutableState<ZoomTransform>,
    limits: ZoomLimits,
) {
    val zoom = event.calculateZoom()
    val pan = event.calculatePan()
    if (zoom == 1f && pan == Offset.Zero) return
    val centroid = event.calculateCentroid(useCurrent = false)
    transform.value = transform.value.transformedBy(limits, zoom, centroid.x, centroid.y, pan.x, pan.y)
    event.changes.forEach { if (it.positionChanged()) it.consume() }
}
