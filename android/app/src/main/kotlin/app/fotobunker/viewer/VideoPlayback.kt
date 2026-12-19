package app.fotobunker.viewer

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.delay

private const val POSITION_POLL_MILLIS = 250L

/** One ExoPlayer and what the controls need to know about it. */
@Stable
class VideoPlayback(
    val player: ExoPlayer,
    startPositionMillis: Long = 0L,
) {
    var isPlaying by mutableStateOf(false)
    var positionMillis by mutableLongStateOf(startPositionMillis)
    var durationMillis by mutableLongStateOf(0L)

    /** True once playing has started and a frame is on screen; until then the poster stays, which looks the same and is never empty. */
    var hasFrame by mutableStateOf(false)
    private var firstFrameRendered = false
    var failed by mutableStateOf(false)

    val listener =
        object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                this@VideoPlayback.isPlaying = isPlaying
                if (isPlaying && firstFrameRendered) hasFrame = true
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (player.duration > 0) durationMillis = player.duration
                if (playbackState == Player.STATE_ENDED) positionMillis = player.duration.coerceAtLeast(0)
            }

            override fun onRenderedFirstFrame() {
                firstFrameRendered = true
                if (player.isPlaying) hasFrame = true
            }

            override fun onPlayerError(error: PlaybackException) {
                failed = true
            }
        }

    fun togglePlay() {
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        if (player.isPlaying) player.pause() else player.play()
    }

    fun seekTo(millis: Long) {
        player.seekTo(millis)
        positionMillis = millis
    }

    /** Where the video is and whether it should be playing, for rebuilding the screen; an ended video resumes paused. */
    fun resume() = VideoResume(player.currentPosition, player.playWhenReady && player.playbackState != Player.STATE_ENDED)

    fun retry() {
        failed = false
        player.prepare()
    }
}

@androidx.annotation.OptIn(UnstableApi::class) // DefaultMediaSourceFactory is Media3's unstable API
private fun newPlayer(
    context: Context,
    url: String,
    dataSourceFactory: DataSource.Factory,
    resume: VideoResume?,
): ExoPlayer =
    ExoPlayer
        .Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
        .build()
        .apply {
            setMediaItem(MediaItem.fromUri(url))
            if (resume != null) {
                seekTo(resume.positionMillis)
                playWhenReady = resume.playing
            }
            prepare()
        }

/**
 * A player for [url] that lives while this is composed: it is released when the page leaves the screen, and paused
 * whenever the app goes to the background. It starts paused, with the poster shown until playback starts, unless the screen
 * is being rebuilt (a rotation): then [resume] puts it back where it was, and [onResume] gets where it is when it goes.
 */
@Composable
fun rememberVideoPlayback(
    url: String,
    dataSourceFactory: DataSource.Factory,
    resume: VideoResume?,
    onResume: (VideoResume?) -> Unit,
): VideoPlayback {
    val context = LocalContext.current
    val playback = remember(url) { VideoPlayback(newPlayer(context, url, dataSourceFactory, resume), resume?.positionMillis ?: 0L) }
    val activity = remember(context) { context.findActivity() }
    DisposableEffect(playback) {
        playback.player.addListener(playback.listener)
        onDispose {
            // Only a rotation keeps the place; swiping away or closing starts the video from the beginning next time.
            onResume(if (activity?.isChangingConfigurations == true) playback.resume() else null)
            playback.player.removeListener(playback.listener)
            playback.player.release()
        }
    }
    // A rotation stops the activity too, and the new one picks the video up where it was; going to the background pauses it.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (activity?.isChangingConfigurations != true) playback.player.pause() }
    LaunchedEffect(playback, playback.isPlaying) {
        while (playback.isPlaying) {
            playback.positionMillis = playback.player.currentPosition
            delay(POSITION_POLL_MILLIS)
        }
    }
    return playback
}

private tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
