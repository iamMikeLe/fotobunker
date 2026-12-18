package app.fotobunker.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import app.fotobunker.library.ERROR_CODE_HEADER
import app.fotobunker.library.ThumbnailFailure
import app.fotobunker.library.thumbnailFailure
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.network.HttpException
import coil3.request.ImageRequest
import kotlinx.coroutines.delay

/** How the screen-size preview of one item is doing. */
enum class PreviewState { LOADING, LOADED, NOT_READY, FAILED }

/**
 * The screen-size preview from `GET /media/{id}/preview`. While the server is still building it, this asks again as
 * the server says ([thumbnailFailure] decides how long to wait); a preview that cannot be built reports FAILED.
 */
@Composable
fun PreviewImage(
    mediaId: String,
    serverAddress: String,
    imageLoader: ImageLoader,
    contentDescription: String?,
    onState: (PreviewState) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var attempt by remember(mediaId) { mutableIntStateOf(0) }
    var failure by remember(mediaId) { mutableStateOf<ThumbnailFailure?>(null) }
    LaunchedEffect(failure) {
        val retry = failure as? ThumbnailFailure.RetryLater ?: return@LaunchedEffect
        delay(retry.delayMillis)
        attempt += 1
        failure = null
    }
    Box(modifier) {
        key(attempt) {
            AsyncImage(
                model = ImageRequest.Builder(context).data("$serverAddress/api/v1/media/$mediaId/preview").build(),
                contentDescription = contentDescription,
                imageLoader = imageLoader,
                contentScale = ContentScale.Fit,
                modifier = Modifier.matchParentSize(),
                onSuccess = { onState(PreviewState.LOADED) },
                onError = { state ->
                    val error = state.result.throwable as? HttpException
                    val result =
                        thumbnailFailure(
                            error?.response?.code,
                            error?.response?.headers?.get(ERROR_CODE_HEADER),
                            error?.response?.headers?.get("Retry-After"),
                            attempt,
                        )
                    failure = result
                    onState(if (result is ThumbnailFailure.RetryLater) PreviewState.NOT_READY else PreviewState.FAILED)
                },
            )
        }
    }
}
