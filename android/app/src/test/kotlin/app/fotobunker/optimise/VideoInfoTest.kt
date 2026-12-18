package app.fotobunker.optimise

import app.fotobunker.optimise.video.VideoInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoInfoTest {
    private fun info(
        frameRate: Float,
        captureFrameRate: Float? = null,
    ) = VideoInfo(1920, 1080, frameRate, colorTransfer = null, captureFrameRate = captureFrameRate)

    @Test
    fun `a 30 or 60 fps video is not slow motion`() {
        assertFalse(info(30f).isSlowMotion)
        assertFalse(info(59.94f).isSlowMotion)
    }

    @Test
    fun `a video above 65 fps is slow motion`() {
        assertTrue(info(120f).isSlowMotion)
        assertTrue(info(240f).isSlowMotion)
    }

    @Test
    fun `a capture frame rate equal to the playback rate is a normal video`() {
        assertFalse(info(30f, captureFrameRate = 30f).isSlowMotion)
        assertFalse(info(60f, captureFrameRate = 60f).isSlowMotion)
    }

    @Test
    fun `a capture frame rate far above the playback rate is slow motion`() {
        assertTrue(info(30f, captureFrameRate = 240f).isSlowMotion)
    }
}
