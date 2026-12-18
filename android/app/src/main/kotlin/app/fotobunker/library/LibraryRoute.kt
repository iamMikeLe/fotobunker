package app.fotobunker.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems

/** Connects the Library screen to its view model and to paging. */
@Composable
fun LibraryRoute(
    onOpen: (mediaId: String) -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val rows = viewModel.rows.collectAsLazyPagingItems()
    val state by viewModel.state.collectAsStateWithLifecycle()
    var refreshGeneration by remember { mutableIntStateOf(0) }
    LibraryScreen(
        rows = rows,
        state = state,
        imageLoader = viewModel.imageLoader,
        refreshGeneration = refreshGeneration,
        onRefresh = {
            refreshGeneration += 1
            rows.refresh()
            viewModel.refreshStorage()
        },
        onOpen = onOpen,
    )
}
