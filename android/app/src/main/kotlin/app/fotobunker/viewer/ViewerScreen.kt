package app.fotobunker.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.media3.datasource.DataSource
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import app.fotobunker.R
import app.fotobunker.library.ErrorState
import app.fotobunker.library.TimelineItem
import app.fotobunker.theme.FotobunkerTheme
import app.fotobunker.theme.ViewerTheme
import coil3.ImageLoader
import java.time.ZoneId

/** The viewer: swipe between photos and videos of the timeline, with details and delete. Always dark. */
@Composable
fun ViewerScreen(
    startId: String,
    items: LazyPagingItems<TimelineItem>,
    state: ViewerUiState,
    imageLoader: ImageLoader,
    dataSourceFactory: DataSource.Factory,
    videoResume: (String) -> VideoResume?,
    onVideoResume: (String, VideoResume?) -> Unit,
    onDelete: (String) -> Unit,
    onDismissDeleteFailure: () -> Unit,
    onClose: () -> Unit,
) {
    ViewerTheme {
        val colors = FotobunkerTheme.colors
        val title = stringResource(R.string.title_viewer)
        LightSystemBarIcons()
        Box(
            Modifier
                .fillMaxSize()
                .background(colors.background)
                .semantics { paneTitle = title },
        ) {
            // The photo on screen now, not the one opened first, is what a rebuilt screen (rotation, process death) comes back to.
            var shownId by rememberSaveable { mutableStateOf(startId) }
            var shownIndex by rememberSaveable { mutableStateOf<Int?>(null) }
            val placement = rememberPlacement(shownId, shownIndex, items, onClose)
            if (placement is Placement.Failed) {
                ErrorState(items::retry, Modifier.align(Alignment.Center), R.string.viewer_unavailable)
            } else if (placement !is Placement.Found || state.serverAddress == null) {
                CircularProgressIndicator(Modifier.align(Alignment.Center), color = colors.accentOnDark)
            } else {
                ViewerContent(
                    placement.index,
                    items,
                    state,
                    state.serverAddress,
                    imageLoader,
                    dataSourceFactory,
                    videoResume,
                    onVideoResume,
                    { id, index ->
                        shownId = id
                        shownIndex = index
                    },
                    onDelete,
                    onDismissDeleteFailure,
                    onClose,
                )
            }
        }
    }
}

@Composable
private fun ViewerContent(
    startIndex: Int,
    items: LazyPagingItems<TimelineItem>,
    state: ViewerUiState,
    serverAddress: String,
    imageLoader: ImageLoader,
    dataSourceFactory: DataSource.Factory,
    videoResume: (String) -> VideoResume?,
    onVideoResume: (String, VideoResume?) -> Unit,
    onShown: (id: String, index: Int) -> Unit,
    onDelete: (String) -> Unit,
    onDismissDeleteFailure: () -> Unit,
    onClose: () -> Unit,
) = key(startIndex) {
    // a different start position builds a new pager, so a stale saved page is not restored over it
    val pagerState = rememberPagerState(initialPage = startIndex) { items.itemCount }
    val scope = rememberCoroutineScope()
    var zoomed by remember { mutableStateOf(false) }
    var showInfo by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    // The page index can briefly be past the end right after a delete, so read it without throwing.
    val current = items.itemSnapshotList.getOrNull(pagerState.currentPage)
    LaunchedEffect(current?.id, pagerState.currentPage) { current?.let { onShown(it.id, pagerState.currentPage) } }
    val failedMessage = stringResource(R.string.viewer_delete_failed)
    LaunchedEffect(state.deleteFailed) {
        if (state.deleteFailed != null) {
            snackbar.showSnackbar(failedMessage)
            onDismissDeleteFailure()
        }
    }
    // The last item was deleted, or the list came back empty.
    LaunchedEffect(items.itemCount, items.loadState.refresh) {
        if (items.itemCount == 0 && items.loadState.refresh is LoadState.NotLoading) onClose()
    }
    val locale = LocalConfiguration.current.locales[0]
    val info = current?.let { viewerInfo(it, ZoneId.systemDefault(), locale) }
    // The picture's background runs under the system bars; the controls stay clear of them.
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        TopBar(info, onClose)
        Box(Modifier.weight(1f).fillMaxWidth().pagerAccessibility(pagerState, scope)) {
            HorizontalPager(
                state = pagerState,
                key = { items.itemSnapshotList.getOrNull(it)?.id ?: it },
                userScrollEnabled = !zoomed,
                beyondViewportPageCount = 0,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val item = items[page]
                if (item != null) {
                    ViewerPage(
                        item,
                        serverAddress,
                        imageLoader,
                        dataSourceFactory,
                        pagerState.settledPage == page,
                        videoResume,
                        onVideoResume,
                    ) {
                        zoomed = it
                    }
                }
            }
            // A page that did not load: the photo on screen stays, with the error and a retry over its bottom edge.
            if (loadFailed(items.loadState.refresh, items.loadState.append)) {
                ErrorState(
                    items::retry,
                    Modifier.align(Alignment.BottomCenter).background(FotobunkerTheme.colors.scrim),
                    R.string.viewer_unavailable,
                    compact = true,
                )
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
        if (showInfo && info != null) InfoPanel(info, Modifier.padding(horizontal = 16.dp).padding(top = 12.dp))
        ActionBar(
            showInfo = showInfo,
            canDelete = current != null && !state.deleting,
            onToggleInfo = { showInfo = !showInfo },
            onDelete = { confirmDelete = true },
        )
    }
    if (confirmDelete && current != null) {
        ConfirmDelete(
            onConfirm = {
                confirmDelete = false
                onDelete(current.id)
            },
            onCancel = { confirmDelete = false },
        )
    }
}

@Composable
private fun ViewerPage(
    item: TimelineItem,
    serverAddress: String,
    imageLoader: ImageLoader,
    dataSourceFactory: DataSource.Factory,
    isCurrent: Boolean,
    videoResume: (String) -> VideoResume?,
    onVideoResume: (String, VideoResume?) -> Unit,
    onZoomChanged: (Boolean) -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val date = viewerInfo(item, ZoneId.systemDefault(), locale).date
    if (item.isVideo) {
        val description = stringResource(R.string.library_item_video, app.fotobunker.library.formatDuration(item.durationMillis ?: 0), date)
        VideoPage(
            item,
            serverAddress,
            imageLoader,
            dataSourceFactory,
            description,
            isCurrent,
            videoResume(item.id),
        ) { onVideoResume(item.id, it) }
    } else {
        PhotoPage(item, serverAddress, imageLoader, stringResource(R.string.library_item_photo, date), isCurrent, onZoomChanged)
    }
}
