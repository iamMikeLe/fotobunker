package app.fotobunker.upload

import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.fotobunker.R
import app.fotobunker.theme.FotobunkerTheme
import coil3.compose.AsyncImage

/** One queue entry: thumbnail, name, status, progress and the before and after sizes. */
@Composable
fun UploadItemRow(
    item: UploadItem,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = FotobunkerTheme.colors
    val context = LocalContext.current
    val status = statusText(item)
    val statusColor =
        when (item.status) {
            UploadStatus.DONE, UploadStatus.DUPLICATE -> colors.accent
            UploadStatus.FAILED -> MaterialTheme.colorScheme.error
            UploadStatus.QUEUED -> colors.textMuted
            else -> colors.text
        }
    Row(
        modifier
            .fillMaxWidth()
            .clip(FotobunkerTheme.cardShape)
            .background(colors.surface)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(52.dp).clip(FotobunkerTheme.thumbShape).background(colors.tiles[(item.id % colors.tiles.size).toInt()]),
            contentAlignment = Alignment.Center,
        ) {
            if (item.kind == MediaKind.PHOTO) {
                AsyncImage(
                    model = Uri.parse(item.sourceUri),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(52.dp),
                )
            } else {
                Icon(
                    painterResource(R.drawable.ic_play),
                    stringResource(R.string.upload_video_preview),
                    Modifier.size(16.dp),
                    tint = colors.onTile,
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // The status drops under the name when there is no room for both.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.displayName,
                    Modifier.weight(1f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.text,
                )
                Text(status, style = MaterialTheme.typography.labelMedium, color = statusColor, maxLines = 1)
            }
            ProgressBar(if (item.status.isFinished) 1f else item.progress)
            Text(
                sizeText(item) { Formatter.formatShortFileSize(context, it) },
                style = MaterialTheme.typography.labelMedium,
                color = colors.textMuted,
            )
            if (item.status == UploadStatus.FAILED) {
                Text(
                    stringResource(failureMessage(item.failure)),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        if (item.status == UploadStatus.FAILED) {
            TextButton(onClick = onRetry, Modifier.height(48.dp)) { Text(stringResource(R.string.upload_retry)) }
        }
    }
}

@Composable
private fun ProgressBar(fraction: Float) {
    val colors = FotobunkerTheme.colors
    Box(
        Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(FotobunkerTheme.trackShape)
            .background(colors.track),
    ) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().background(colors.accent))
    }
}

@Composable
private fun statusText(item: UploadItem): String =
    when (item.status) {
        UploadStatus.QUEUED -> stringResource(R.string.upload_status_waiting)
        UploadStatus.HASHING -> stringResource(R.string.upload_status_checking)
        UploadStatus.OPTIMISING -> stringResource(R.string.upload_status_compressing)
        UploadStatus.UPLOADING -> stringResource(R.string.upload_status_uploading, (item.progress * PERCENT).toInt())
        UploadStatus.DONE -> stringResource(R.string.upload_status_done)
        UploadStatus.DUPLICATE -> stringResource(R.string.upload_status_duplicate)
        UploadStatus.FAILED -> stringResource(R.string.upload_status_failed)
    }

private const val PERCENT = 100

private fun failureMessage(reason: FailureReason?): Int =
    when (reason) {
        FailureReason.TOO_LARGE -> R.string.upload_failed_too_large
        FailureReason.UNSUPPORTED -> R.string.upload_failed_unsupported
        FailureReason.SOURCE_UNAVAILABLE -> R.string.upload_failed_source
        FailureReason.TOO_MANY_RETRIES -> R.string.upload_failed_retries
        FailureReason.REJECTED, null -> R.string.upload_failed_rejected
    }

// "6.1 MB → 1.8 MB" once the size after optimising is known, else just the original.
@Composable
private fun sizeText(
    item: UploadItem,
    format: (Long) -> String,
): String {
    val optimised = item.optimisedBytes
    return if (optimised ==
        null
    ) {
        format(item.originalBytes)
    } else {
        stringResource(R.string.upload_sizes_before_after, format(item.originalBytes), format(optimised))
    }
}
