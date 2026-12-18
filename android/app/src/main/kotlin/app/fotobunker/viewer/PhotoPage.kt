package app.fotobunker.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.fotobunker.R
import app.fotobunker.library.TimelineItem
import app.fotobunker.theme.FotobunkerTheme
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Size

// The largest side the full file is decoded at; a bigger photo is scaled down to fit in memory.
private const val FULL_SIDE_PIXELS = 4096

/**
 * A photo: the screen-size preview at once, then the full file over it once this page is the one on screen. The tile
 * colour and a spinner show while the preview is built; if neither the preview nor the file loads, a message does.
 */
@Composable
fun PhotoPage(
    item: TimelineItem,
    serverAddress: String,
    imageLoader: ImageLoader,
    description: String,
    isCurrent: Boolean,
    onZoomChanged: (Boolean) -> Unit,
) {
    val colors = FotobunkerTheme.colors
    var previewState by remember(item.id) { mutableStateOf(PreviewState.LOADING) }
    var fullState by remember(item.id) { mutableStateOf(PreviewState.LOADING) }
    val transform = remember(item.id) { mutableStateOf(ZoomTransform()) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    val zoomed = transform.value.isZoomed
    LaunchedEffect(zoomed) { onZoomChanged(zoomed) }
    DisposableEffect(item.id) { onDispose { onZoomChanged(false) } }
    Box(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { viewSize = it }
            .zoomable(transform) { ZoomLimits.forImage(viewSize.width.toFloat(), viewSize.height.toFloat(), item.width, item.height) }
            .semantics { contentDescription = description },
    ) {
        val nothingYet = previewState != PreviewState.LOADED && fullState != PreviewState.LOADED
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = transform.value.scale
                    scaleY = transform.value.scale
                    translationX = transform.value.offsetX
                    translationY = transform.value.offsetY
                }.background(if (nothingYet) colors.tiles[0] else colors.background),
        ) {
            PreviewImage(
                mediaId = item.id,
                serverAddress = serverAddress,
                imageLoader = imageLoader,
                contentDescription = null,
                onState = { previewState = it },
                modifier = Modifier.fillMaxSize(),
            )
            if (isCurrent) FullImage(item.id, serverAddress, imageLoader) { fullState = it }
        }
        if (nothingYet) Placeholder(previewState, fullState)
    }
}

@Composable
private fun FullImage(
    mediaId: String,
    serverAddress: String,
    imageLoader: ImageLoader,
    onState: (PreviewState) -> Unit,
) {
    val context = LocalContext.current
    AsyncImage(
        model =
            ImageRequest
                .Builder(context)
                .data("$serverAddress/api/v1/media/$mediaId/file")
                .size(Size(FULL_SIDE_PIXELS, FULL_SIDE_PIXELS))
                // The full file is large and seen once: keep it out of the shared thumbnail caches.
                .diskCachePolicy(CachePolicy.DISABLED)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .crossfade(true)
                .build(),
        contentDescription = null,
        imageLoader = imageLoader,
        contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize(),
        onSuccess = { onState(PreviewState.LOADED) },
        onError = { onState(PreviewState.FAILED) },
    )
}

@Composable
private fun Placeholder(
    previewState: PreviewState,
    fullState: PreviewState,
) {
    val colors = FotobunkerTheme.colors
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (previewState == PreviewState.FAILED && fullState == PreviewState.FAILED) {
            Text(stringResource(R.string.viewer_unavailable), style = MaterialTheme.typography.bodyMedium, color = colors.onTile)
        } else {
            CircularProgressIndicator(color = colors.accentOnDark)
            if (previewState == PreviewState.NOT_READY) {
                Text(
                    stringResource(R.string.viewer_preview_preparing),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onTile,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
                )
            }
        }
    }
}
