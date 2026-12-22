package app.fotobunker.library

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import app.fotobunker.albums.AddToAlbumDialog

/** Connects the Library screen to its view model and to paging. */
@Composable
fun LibraryRoute(
    onOpen: (mediaId: String) -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val rows = viewModel.rows.collectAsLazyPagingItems()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val selected by viewModel.selection.ids.collectAsStateWithLifecycle()
    var refreshGeneration by remember { mutableIntStateOf(0) }
    // Another screen (the trash) can ask for a refresh while this one is away; the number seen survives that.
    val requested by viewModel.refreshVersion.collectAsStateWithLifecycle()
    var seen by rememberSaveable { mutableIntStateOf(requested) }
    LaunchedEffect(requested) {
        if (requested != seen) {
            seen = requested
            refreshGeneration += 1
            rows.refresh()
            viewModel.refreshStorage()
        }
    }
    var choosingAlbum by rememberSaveable { mutableStateOf(false) }
    var confirmingTrash by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = selected.isNotEmpty()) { viewModel.selection.clear() }
    LibraryScreen(
        rows = rows,
        state = state,
        selected = selected,
        imageLoader = viewModel.imageLoader,
        refreshGeneration = refreshGeneration,
        onRefresh = {
            refreshGeneration += 1
            rows.refresh()
            viewModel.refreshStorage()
        },
        onOpen = onOpen,
        onToggleSelect = viewModel.selection::toggle,
        onClearSelection = viewModel.selection::clear,
        onAddToAlbum = { choosingAlbum = true },
        onTrash = { confirmingTrash = true },
        onDismissTrashFailure = viewModel::clearTrashFailure,
    )
    if (confirmingTrash && selected.isNotEmpty()) {
        TrashSelectionDialog(
            count = selected.size,
            onConfirm = {
                confirmingTrash = false
                viewModel.trashSelection()
            },
            onDismiss = { confirmingTrash = false },
        )
    }
    if (choosingAlbum && selected.isNotEmpty()) {
        AddToAlbumDialog(
            mediaIds = selected.toList(),
            onDismiss = { choosingAlbum = false },
            onAdded = {
                choosingAlbum = false
                viewModel.selection.clear()
            },
        )
    }
}
