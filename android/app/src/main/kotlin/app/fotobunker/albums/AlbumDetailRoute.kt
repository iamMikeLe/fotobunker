package app.fotobunker.albums

import androidx.activity.compose.BackHandler
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import app.fotobunker.R
import app.fotobunker.library.TrashSelectionDialog
import app.fotobunker.theme.FotobunkerTheme

/** Connects an album's grid to its view model, and owns the rename and delete dialogs. */
@Composable
fun AlbumDetailRoute(
    onBack: () -> Unit,
    onOpenMedia: (mediaId: String) -> Unit,
    viewModel: AlbumDetailViewModel = hiltViewModel(),
) {
    val rows = viewModel.rows.collectAsLazyPagingItems()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val selected by viewModel.selection.ids.collectAsStateWithLifecycle()
    var refreshGeneration by remember { mutableIntStateOf(0) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    var confirmingTrash by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.deleted) { if (state.deleted) onBack() }
    LaunchedEffect(state.renamed) {
        if (state.renamed) {
            renaming = false
            viewModel.renameHandled()
        }
    }
    BackHandler(enabled = selected.isNotEmpty()) { viewModel.selection.clear() }
    AlbumDetailScreen(
        state = state,
        rows = rows,
        selected = selected,
        imageLoader = viewModel.imageLoader,
        refreshGeneration = refreshGeneration,
        actions =
            AlbumDetailActions(
                onBack = onBack,
                onOpenMedia = onOpenMedia,
                onRefresh = {
                    refreshGeneration += 1
                    rows.refresh()
                    viewModel.refresh()
                },
                onRename = {
                    viewModel.clearActionFailure()
                    renaming = true
                },
                onDelete = { confirmingDelete = true },
                onToggleSelect = viewModel.selection::toggle,
                onClearSelection = viewModel.selection::clear,
                onSetCover = viewModel::setCoverFromSelection,
                onRemove = viewModel::removeSelection,
                onTrash = { confirmingTrash = true },
                onDismissTrashFailure = viewModel::clearTrashFailure,
                onDismissFailure = viewModel::clearActionFailure,
            ),
    )
    if (renaming) {
        AlbumNameDialog(
            title = R.string.album_rename_title,
            confirmLabel = R.string.album_rename_confirm,
            initialName = state.album?.name.orEmpty(),
            failure = state.actionFailure,
            working = state.working,
            onConfirm = viewModel::rename,
            onDismiss = {
                viewModel.clearActionFailure()
                renaming = false
            },
        )
    }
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
    if (confirmingDelete) {
        val colors = FotobunkerTheme.colors
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            containerColor = colors.surface,
            title = { Text(stringResource(R.string.album_delete_title, state.album?.name.orEmpty())) },
            text = { Text(stringResource(R.string.album_delete_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingDelete = false
                        viewModel.delete()
                    },
                ) { Text(stringResource(R.string.album_delete_confirm), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) { Text(stringResource(R.string.album_cancel), color = colors.accent) }
            },
        )
    }
}
