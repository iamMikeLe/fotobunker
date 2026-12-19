package app.fotobunker.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.ui.PlayerView
import app.fotobunker.R
import app.fotobunker.library.TimelineItem
import app.fotobunker.library.formatDuration
import app.fotobunker.theme.FotobunkerTheme
import coil3.ImageLoader

/**
 * A video: its poster frame, and once this page is the one on screen the player with a play button and a seek bar.
 * Seeking makes the player ask the server for a byte range, so it works on long videos without downloading them.
 */
@Composable
fun VideoPage(
    item: TimelineItem,
    serverAddress: String,
    imageLoader: ImageLoader,
    dataSourceFactory: DataSource.Factory,
    description: String,
    isCurrent: Boolean,
    resume: VideoResume?,
    onResume: (VideoResume?) -> Unit,
) {
    val url = "$serverAddress/api/v1/media/${item.id}/file"
    val playback = if (isCurrent) rememberVideoPlayback(url, dataSourceFactory, resume, onResume) else null
    Column(Modifier.fillMaxSize().semantics { contentDescription = description }) {
        Box(Modifier.weight(1f).fillMaxWidth().background(FotobunkerTheme.colors.tiles[0]), contentAlignment = Alignment.Center) {
            if (playback != null) VideoSurface(playback)
            // The poster stays on top until the player has drawn its first frame.
            if (playback?.hasFrame != true) PreviewImage(item.id, serverAddress, imageLoader, null, {}, Modifier.fillMaxSize())
            if (playback?.failed == true) {
                VideoError(playback::retry)
            } else if (playback?.isPlaying != true) {
                PlayGlyph()
            }
        }
        if (playback != null) SeekBar(playback, playback.durationMillis.takeIf { it > 0 } ?: item.durationMillis ?: 0)
    }
}

@androidx.annotation.OptIn(UnstableApi::class) // the shutter colour is Media3's unstable API
@Composable
private fun VideoSurface(playback: VideoPlayback) {
    val label = stringResource(if (playback.isPlaying) R.string.viewer_pause else R.string.viewer_play)
    AndroidView(
        factory = { context ->
            PlayerView(context).apply {
                useController = false
                // Transparent until the first frame, so the poster shows meanwhile.
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                player = playback.player
            }
        },
        // Invisible until the first frame, so the poster is not hidden by an empty black surface.
        modifier = Modifier.fillMaxSize().alpha(if (playback.hasFrame) 1f else 0f),
    )
    Box(Modifier.fillMaxSize().focusRing().clickable(onClickLabel = label, role = Role.Button, onClick = playback::togglePlay))
}

@Composable
private fun PlayGlyph() {
    val colors = FotobunkerTheme.colors
    Box(
        Modifier.size(72.dp).clip(CircleShape).background(colors.scrim),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_play), contentDescription = null, tint = colors.onTile, modifier = Modifier.size(32.dp))
    }
}

@Composable
private fun VideoError(onRetry: () -> Unit) {
    Column(
        Modifier.background(FotobunkerTheme.colors.scrim).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.viewer_video_error),
            color = FotobunkerTheme.colors.onTile,
            style = MaterialTheme.typography.bodyMedium,
        )
        Button(onClick = onRetry) { Text(stringResource(R.string.viewer_retry)) }
    }
}

@Composable
private fun SeekBar(
    playback: VideoPlayback,
    durationMillis: Long,
) {
    val colors = FotobunkerTheme.colors
    var dragging by remember { mutableStateOf<Float?>(null) }
    val position = dragging ?: playback.positionMillis.toFloat()
    val total = durationMillis.coerceAtLeast(1)
    val seekLabel = stringResource(R.string.viewer_seek)
    val state = stringResource(R.string.viewer_seek_state, formatDuration(position.toLong()), formatDuration(durationMillis))
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Slider(
            value = position.coerceIn(0f, total.toFloat()),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { playback.seekTo(it.toLong()) }
                dragging = null
            },
            valueRange = 0f..total.toFloat(),
            colors =
                SliderDefaults.colors(
                    thumbColor = colors.surface,
                    activeTrackColor = colors.accentOnDark,
                    inactiveTrackColor = colors.track,
                ),
            modifier =
                Modifier.semantics {
                    contentDescription = seekLabel
                    stateDescription = state
                },
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatDuration(position.toLong()), style = MaterialTheme.typography.labelMedium, color = colors.textMuted)
            Text(formatDuration(durationMillis), style = MaterialTheme.typography.labelMedium, color = colors.textMuted)
        }
    }
}
