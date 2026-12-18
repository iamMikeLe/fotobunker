package app.fotobunker.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomTransformTest {
    private val square = ZoomLimits.forImage(viewWidth = 100f, viewHeight = 100f, imageWidth = 50, imageHeight = 50)

    @Test
    fun `pinching in zooms about the middle and never past the maximum`() {
        val zoomed = ZoomTransform().transformedBy(square, zoom = 2f, centroidX = 50f, centroidY = 50f, panX = 0f, panY = 0f)
        assertEquals(2f, zoomed.scale, 0.001f)
        assertEquals(0f, zoomed.offsetX, 0.001f)
        assertTrue(zoomed.isZoomed)
        assertEquals(square.maxScale, ZoomTransform().transformedBy(square, 100f, 50f, 50f, 0f, 0f).scale, 0.001f)
    }

    @Test
    fun `pinching out stops at the whole picture and recentres it`() {
        val back = ZoomTransform(2f, 30f, 10f).transformedBy(square, zoom = 0.1f, centroidX = 50f, centroidY = 50f, panX = 0f, panY = 0f)
        assertEquals(ZoomTransform(), back)
        assertFalse(back.isZoomed)
    }

    @Test
    fun `a picture that is not zoomed cannot be dragged`() {
        val same = ZoomTransform().transformedBy(square, zoom = 1f, centroidX = 50f, centroidY = 50f, panX = 40f, panY = 40f)
        assertEquals(ZoomTransform(), same)
    }

    @Test
    fun `dragging stops at the picture's edge`() {
        val pulled = ZoomTransform(2f).transformedBy(square, 1f, 50f, 50f, panX = 80f, panY = -80f)
        assertEquals(50f, pulled.offsetX, 0.001f)
        assertEquals(-50f, pulled.offsetY, 0.001f)
    }

    @Test
    fun `a letterboxed picture can only be dragged along the side that overflows`() {
        // A 100x100 picture in a 100x200 view: zoomed 2x it is 200 wide (overflows) and 200 tall (just fills).
        val tall = ZoomLimits.forImage(viewWidth = 100f, viewHeight = 200f, imageWidth = 10, imageHeight = 10)
        val pulled = ZoomTransform(2f).transformedBy(tall, 1f, 50f, 100f, panX = 30f, panY = 30f)
        assertEquals(30f, pulled.offsetX, 0.001f)
        assertEquals(0f, pulled.offsetY, 0.001f)
    }

    @Test
    fun `the point under the fingers stays under them`() {
        // Pinching at the right edge: the right edge of the picture stays at the right edge of the view.
        val zoomed = ZoomTransform().transformedBy(square, zoom = 2f, centroidX = 100f, centroidY = 50f, panX = 0f, panY = 0f)
        assertEquals(-50f, zoomed.offsetX, 0.001f)
        assertEquals(0f, zoomed.offsetY, 0.001f)
    }

    @Test
    fun `a double tap zooms in on the tapped point and a second one zooms out`() {
        val zoomed = ZoomTransform().toggledAt(square, tapX = 100f, tapY = 50f)
        assertEquals(DOUBLE_TAP_SCALE, zoomed.scale, 0.001f)
        assertTrue(zoomed.offsetX < 0f)
        assertEquals(ZoomTransform(), zoomed.toggledAt(square, 10f, 10f))
    }
}
