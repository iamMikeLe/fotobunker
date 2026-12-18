package app.fotobunker.optimise

import app.fotobunker.optimise.photo.PixelSize
import app.fotobunker.optimise.photo.resultIsSmaller
import app.fotobunker.optimise.photo.targetSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoSizingTest {
    @Test
    fun `a landscape photo is scaled so its long side is the preset's`() {
        assertEquals(PixelSize(4000, 3000), targetSize(width = 8000, height = 6000, longSide = 4000))
    }

    @Test
    fun `a portrait photo is scaled by its height`() {
        assertEquals(PixelSize(1500, 2000), targetSize(width = 3000, height = 4000, longSide = 2000))
    }

    @Test
    fun `a photo smaller than the preset is never scaled up`() {
        assertEquals(PixelSize(1200, 800), targetSize(width = 1200, height = 800, longSide = 4000))
    }

    @Test
    fun `a photo exactly the preset size is kept as it is`() {
        assertEquals(PixelSize(4000, 3000), targetSize(width = 4000, height = 3000, longSide = 4000))
    }

    @Test
    fun `no long side keeps the full size`() {
        assertEquals(PixelSize(8000, 6000), targetSize(width = 8000, height = 6000, longSide = null))
    }

    @Test
    fun `the short side is rounded to the nearest pixel and is never zero`() {
        assertEquals(PixelSize(2560, 1441), targetSize(width = 4080, height = 2297, longSide = 2560))
        assertEquals(PixelSize(2560, 1), targetSize(width = 100_000, height = 40, longSide = 2560))
    }

    @Test
    fun `a result that is not smaller than the original is not worth uploading`() {
        assertTrue(resultIsSmaller(resultBytes = 999, originalBytes = 1000))
        assertFalse(resultIsSmaller(resultBytes = 1000, originalBytes = 1000))
        assertFalse(resultIsSmaller(resultBytes = 1001, originalBytes = 1000))
    }
}
