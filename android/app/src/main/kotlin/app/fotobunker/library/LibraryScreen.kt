package app.fotobunker.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import app.fotobunker.R
import coil3.ImageLoader

/** The timeline: storage card, then photos and videos in a grid under month headers. State comes in, events go out. */
@Composable
fun LibraryScreen(
    rows: LazyPagingItems<TimelineRow>,
    state: LibraryUiState,
    selected: Set<String>,
    imageLoader: ImageLoader,
    refreshGeneration: Int,
    onRefresh: () -> Unit,
    onOpen: (mediaId: String) -> Unit,
    onToggleSelect: (mediaId: String) -> Unit,
    onClearSelection: () -> Unit,
    onAddToAlbum: () -> Unit,
    onTrash: () -> Unit,
    onDismissTrashFailure: () -> Unit,
) {
    Column {
        if (selected.isNotEmpty()) {
            SelectionBar(selected.size, isFull = selected.size >= MAX_SELECTION, onClear = onClearSelection) {
                SelectionAction(stringResource(R.string.album_add_title), onAddToAlbum, enabled = !state.trashing)
                SelectionAction(stringResource(R.string.trash_selection_action), onTrash, enabled = !state.trashing)
            }
        }
        if (state.trashNotMoved > 0) TrashFailureRow(state.trashNotMoved, onDismissTrashFailure)
        TimelineGrid(
            rows = rows,
            serverAddress = state.serverAddress,
            imageLoader = imageLoader,
            refreshGeneration = refreshGeneration,
            selected = selected,
            onRefresh = onRefresh,
            onOpen = onOpen,
            onToggleSelect = onToggleSelect,
            empty = { Message(stringResource(R.string.library_empty_title), stringResource(R.string.library_empty_body)) },
        ) {
            if (selected.isEmpty()) {
                fullWidth {
                    Text(
                        stringResource(R.string.title_library),
                        modifier = Modifier.padding(top = 20.dp, bottom = 12.dp).semantics { heading() },
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }
            state.storage?.let { storage -> fullWidth { StorageCard(storage, Modifier.padding(bottom = 12.dp)) } }
        }
    }
}
