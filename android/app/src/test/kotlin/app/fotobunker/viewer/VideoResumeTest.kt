package app.fotobunker.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoResumeTest {
    @Test
    fun `a rotation keeps the place and whether it was playing`() {
        assertEquals(VideoResume(9_000, true), resumeToKeep(true, VideoResume(9_000, true)))
        assertEquals(VideoResume(9_000, false), resumeToKeep(true, VideoResume(9_000, false)))
    }

    @Test
    fun `swiping away or closing keeps nothing`() {
        assertNull(resumeToKeep(false, VideoResume(9_000, true)))
    }

    @Test
    fun `going to the background pauses but a rotation does not`() {
        assertTrue(pausesOnStop(changingConfigurations = false))
        assertFalse(pausesOnStop(changingConfigurations = true))
    }

    @Test
    fun `a video that ended comes back at the start, paused`() {
        assertEquals(VideoResume(0, false), videoResumeOf(60_000, playWhenReady = true, ended = true))
        assertEquals(VideoResume(5_000, true), videoResumeOf(5_000, playWhenReady = true, ended = false))
    }
}
