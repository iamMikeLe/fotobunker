package app.fotobunker.trash

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import java.time.Instant

/** Connects the trash screen to its view model and to paging. */
@Composable
fun TrashRoute(
    onBack: () -> Unit,
    viewModel: TrashViewModel = hiltViewModel(),
) {
    val items = viewModel.items.collectAsLazyPagingItems()
    val state by viewModel.state.collectAsStateWithLifecycle()
    TrashScreen(
        items = items,
        state = state,
        imageLoader = viewModel.imageLoader,
        now = Instant.now(),
        onBack = onBack,
        onRestore = viewModel::restore,
        onRetry = items::refresh,
    )
}
