package app.fotobunker.optimise

import app.fotobunker.optimise.video.VideoTarget
import app.fotobunker.optimise.video.videoTarget
import org.junit.Assert.assertEquals
import org.junit.Test

class VideoSizingTest {
    private val balanced = BuiltInPresets.balanced

    @Test
    fun `a 4K landscape video at 60 fps becomes 1440p at the 60 fps bitrate`() {
        assertEquals(VideoTarget(2560, 1440, 18_000_000), videoTarget(3840, 2160, 60f, balanced))
    }

    @Test
    fun `a 4K portrait video is scaled by its short side, so it becomes 1440 wide`() {
        assertEquals(VideoTarget(1440, 2560, 12_000_000), videoTarget(2160, 3840, 30f, balanced))
    }

    @Test
    fun `59 point 94 fps counts as 60 and 29 point 97 as 30`() {
        assertEquals(18_000_000, videoTarget(3840, 2160, 59.94f, balanced).bitrate)
        assertEquals(12_000_000, videoTarget(3840, 2160, 29.97f, balanced).bitrate)
    }

    @Test
    fun `a video smaller than the preset is never scaled up`() {
        assertEquals(1280, videoTarget(1280, 720, 30f, balanced).width)
        assertEquals(720, videoTarget(1280, 720, 30f, balanced).height)
        assertEquals(720, videoTarget(720, 1280, 30f, balanced).width)
    }

    @Test
    fun `odd dimensions are rounded down to even`() {
        val target = videoTarget(1921, 1081, 30f, BuiltInPresets.highQuality)
        assertEquals(1920, target.width)
        assertEquals(1080, target.height)
    }

    @Test
    fun `a scaled size keeps the aspect ratio and stays even`() {
        val target = videoTarget(3000, 1999, 30f, balanced)
        assertEquals(1440, target.height)
        assertEquals(0, target.width % 2)
        assertEquals(2160, target.width)
    }

    @Test
    fun `within a bitrate range a smaller picture gets a lower value`() {
        val preset = BuiltInPresets.highQuality
        assertEquals(30_000_000, videoTarget(3840, 2160, 30f, preset).bitrate)
        assertEquals(26_250_000, videoTarget(1920, 1080, 30f, preset).bitrate)
    }
}
