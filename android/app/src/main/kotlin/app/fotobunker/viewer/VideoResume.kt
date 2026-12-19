package app.fotobunker.viewer

import androidx.media3.common.Player

/** Where a video was when the screen was rebuilt, and whether it was playing. */
data class VideoResume(
    val positionMillis: Long,
    val playing: Boolean,
)

/** What to remember of a video that is going away: its place when only the screen is being rebuilt (a rotation), nothing otherwise. */
internal fun resumeToKeep(
    changingConfigurations: Boolean,
    resume: VideoResume,
): VideoResume? = if (changingConfigurations) resume else null

/** The app going to the background pauses a video; a rotation also stops the activity, and must not. */
internal fun pausesOnStop(changingConfigurations: Boolean): Boolean = !changingConfigurations

/** A video that ended comes back at the start, paused, not stuck on its last frame. */
internal fun videoResumeOf(
    positionMillis: Long,
    playWhenReady: Boolean,
    ended: Boolean,
): VideoResume = if (ended) VideoResume(0L, false) else VideoResume(positionMillis, playWhenReady)

/** Puts a new player where the old one was; without a [resume] it stays at the start, paused. */
internal fun Player.restore(resume: VideoResume?) {
    if (resume == null) return
    seekTo(resume.positionMillis)
    playWhenReady = resume.playing
}
