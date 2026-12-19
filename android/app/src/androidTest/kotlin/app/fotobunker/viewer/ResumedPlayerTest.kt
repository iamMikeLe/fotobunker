package app.fotobunker.viewer

import android.net.Uri
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

// A new player built from a resume lands where the old one was; a real ExoPlayer on a sample video.
class ResumedPlayerTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var file: File
    private val players = mutableListOf<Player>()

    @Before
    fun copySample() {
        file = File(instrumentation.targetContext.cacheDir, "viewer-resume-${System.nanoTime()}.mp4")
        instrumentation.context.assets
            .open("video-portrait.mp4")
            .use { input -> file.outputStream().use { input.copyTo(it) } }
    }

    @After
    fun cleanUp() {
        instrumentation.runOnMainSync { players.forEach { it.release() } }
        file.delete()
    }

    private fun player(resume: VideoResume?): Player {
        var built: Player? = null
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            built = newPlayer(context, Uri.fromFile(file).toString(), DefaultDataSource.Factory(context), resume).also { players += it }
        }
        val player = checkNotNull(built)
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            var state = Player.STATE_IDLE
            instrumentation.runOnMainSync { state = player.playbackState }
            if (state == Player.STATE_READY) break
            Thread.sleep(50)
        }
        return player
    }

    private fun <T> onMain(read: () -> T): T {
        var value: T? = null
        instrumentation.runOnMainSync { value = read() }
        @Suppress("UNCHECKED_CAST") // the value was just set on the main thread
        return value as T
    }

    @Test
    fun aResumedPlayerSeeksToTheSavedPositionAndStaysPaused() {
        val player = player(VideoResume(1_000, playing = false))
        assertTrue(onMain { player.currentPosition } >= 900)
        assertFalse(onMain { player.playWhenReady })
    }

    @Test
    fun aResumedPlayerThatWasPlayingKeepsPlaying() {
        val player = player(VideoResume(1_000, playing = true))
        assertTrue(onMain { player.playWhenReady })
    }

    @Test
    fun aNewVideoStartsAtTheBeginningPaused() {
        val player = player(null)
        assertEquals(0L, onMain { player.currentPosition })
        assertFalse(onMain { player.playWhenReady })
    }
}
