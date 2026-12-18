package app.fotobunker.library

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.fotobunker.R
import app.fotobunker.theme.FotobunkerTheme
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.network.HttpException
import coil3.request.ImageRequest
import kotlinx.coroutines.delay
import java.time.ZoneId
import kotlin.math.absoluteValue

/** One square tile: the thumbnail, a placeholder while the server builds it, or a static "no preview" tile. */
@Composable
fun Thumbnail(
    item: TimelineItem,
    serverAddress: String?,
    imageLoader: ImageLoader,
    /** Goes up on every refresh; a thumbnail that failed on the network or the server then loads again. */
    refreshGeneration: Int,
    /** Null for a tile that only shows the picture, such as one in the trash. */
    onOpen: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** True while any tile in the grid is selected: a tap then toggles instead of opening. */
    selecting: Boolean = false,
    selected: Boolean = false,
    /** A long press starts a selection; null where the grid has none. */
    onToggleSelect: (() -> Unit)? = null,
) {
    val colors = FotobunkerTheme.colors
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val date = formatTakenDate(item, ZoneId.systemDefault(), locale)
    val description =
        if (item.isVideo) {
            stringResource(R.string.library_item_video, formatDuration(item.durationMillis ?: 0), date)
        } else {
            stringResource(R.string.library_item_photo, date)
        }
    val selectionState =
        stringResource(if (selected) R.string.selection_selected else R.string.selection_not_selected)
    var attempt by remember(item.id) { mutableIntStateOf(0) }
    var failure by remember(item.id) { mutableStateOf<ThumbnailFailure?>(null) }
    // Waits as the server asked, then loads again; the key below rebuilds the image request.
    LaunchedEffect(failure) {
        val retry = failure as? ThumbnailFailure.RetryLater ?: return@LaunchedEffect
        delay(retry.delayMillis)
        attempt += 1
        failure = null
    }
    LaunchedEffect(refreshGeneration) {
        if (failure == ThumbnailFailure.Transient) {
            failure = null
            attempt += 1
        }
    }
    Box(
        modifier
            .aspectRatio(1f)
            .clip(FotobunkerTheme.thumbShape)
            .background(colors.tiles[item.id.hashCode().absoluteValue % colors.tiles.size])
            // A tile with no way to open or select it, such as one in the trash, is only a picture.
            .then(
                if (onOpen == null && onToggleSelect == null) {
                    Modifier
                } else {
                    Modifier.combinedClickable(
                        onClickLabel =
                            stringResource(
                                when {
                                    !selecting -> R.string.library_open_item
                                    selected -> R.string.selection_deselect
                                    else -> R.string.selection_select
                                },
                            ),
                        role = Role.Button,
                        onLongClickLabel = onToggleSelect?.let { stringResource(R.string.selection_select) },
                        onLongClick = onToggleSelect,
                        onClick = if (selecting && onToggleSelect != null) onToggleSelect else onOpen ?: {},
                    )
                },
            ).semantics {
                contentDescription = description
                if (selecting) stateDescription = selectionState
            },
    ) {
        if (failure == ThumbnailFailure.NoPreview) {
            NoPreviewTile()
        } else if (serverAddress != null) {
            key(attempt) {
                AsyncImage(
                    model =
                        ImageRequest
                            .Builder(context)
                            .data("$serverAddress/api/v1/media/${item.id}/thumb")
                            .build(),
                    contentDescription = null,
                    imageLoader = imageLoader,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                    onError = { state ->
                        val error = state.result.throwable as? HttpException
                        failure =
                            thumbnailFailure(
                                error?.response?.code,
                                error?.response?.headers?.get(ERROR_CODE_HEADER),
                                error?.response?.headers?.get("Retry-After"),
                                attempt,
                            )
                    },
                )
            }
        }
        if (item.isVideo) VideoBadge(item.durationMillis, Modifier.align(Alignment.BottomEnd).padding(6.dp))
        if (selecting) SelectionMarker(selected)
    }
}

@Composable
private fun NoPreviewTile() {
    val colors = FotobunkerTheme.colors
    Column(
        Modifier.fillMaxSize().background(colors.surfaceMuted).padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(R.drawable.ic_info), contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(20.dp))
        Text(
            stringResource(R.string.library_no_preview),
            style = MaterialTheme.typography.labelSmall,
            color = colors.textMuted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun VideoBadge(
    durationMillis: Long?,
    modifier: Modifier = Modifier,
) {
    val colors = FotobunkerTheme.colors
    Row(
        modifier
            .clip(FotobunkerTheme.badgeShape)
            .background(colors.scrim)
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_play), contentDescription = null, tint = colors.onTile, modifier = Modifier.size(9.dp))
        if (durationMillis != null) Text(formatDuration(durationMillis), style = MaterialTheme.typography.labelSmall, color = colors.onTile)
    }
}
