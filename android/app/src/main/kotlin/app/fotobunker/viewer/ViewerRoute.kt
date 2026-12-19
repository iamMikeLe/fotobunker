package app.fotobunker.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import app.fotobunker.library.TimelineItem
import kotlinx.coroutines.flow.Flow

/** Connects the viewer to its view models and to the timeline the library already pages through. */
@Composable
fun ViewerRoute(
    mediaId: String,
    items: Flow<PagingData<TimelineItem>>,
    onDeleted: (String) -> Unit,
    onClose: () -> Unit,
    viewModel: ViewerViewModel = hiltViewModel(),
    media: ViewerMediaViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ViewerScreen(
        startId = mediaId,
        items = items.collectAsLazyPagingItems(),
        state = state,
        imageLoader = media.imageLoader,
        dataSourceFactory = media.dataSourceFactory,
        videoResume = viewModel::videoResume,
        onVideoResume = viewModel::saveVideoResume,
        onDelete = { id -> viewModel.delete(id, onDeleted) },
        onDismissDeleteFailure = viewModel::dismissDeleteFailure,
        onClose = onClose,
    )
}
