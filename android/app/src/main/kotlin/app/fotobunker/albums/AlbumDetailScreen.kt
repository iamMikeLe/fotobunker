package app.fotobunker.albums

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import app.fotobunker.R
import app.fotobunker.library.MAX_SELECTION
import app.fotobunker.library.Message
import app.fotobunker.library.SelectionAction
import app.fotobunker.library.SelectionBar
import app.fotobunker.library.TimelineGrid
import app.fotobunker.library.TimelineRow
import app.fotobunker.library.TrashFailureRow
import app.fotobunker.theme.FotobunkerTheme
import coil3.ImageLoader

/** What the album screen can ask for; one object keeps the screen's parameter list short. */
data class AlbumDetailActions(
    val onBack: () -> Unit,
    val onOpenMedia: (mediaId: String) -> Unit,
    val onRefresh: () -> Unit,
    val onRename: () -> Unit,
    val onDelete: () -> Unit,
    val onToggleSelect: (mediaId: String) -> Unit,
    val onClearSelection: () -> Unit,
    val onSetCover: () -> Unit,
    val onRemove: () -> Unit,
    val onTrash: () -> Unit,
    val onDismissTrashFailure: () -> Unit,
    val onDismissFailure: () -> Unit,
)

/** One album: its name and count, a menu to rename or delete it, and the photos in the library's grid. */
@Composable
fun AlbumDetailScreen(
    state: AlbumDetailUiState,
    rows: LazyPagingItems<TimelineRow>,
    selected: Set<String>,
    imageLoader: ImageLoader,
    refreshGeneration: Int,
    actions: AlbumDetailActions,
) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (selected.isNotEmpty()) {
            SelectionBar(selected.size, isFull = selected.size >= MAX_SELECTION, onClear = actions.onClearSelection) {
                if (selected.size ==
                    1
                ) {
                    SelectionAction(stringResource(R.string.album_set_cover), actions.onSetCover, enabled = !state.working)
                }
                SelectionAction(stringResource(R.string.album_remove_items), actions.onRemove, enabled = !state.working)
                SelectionAction(stringResource(R.string.trash_selection_action), actions.onTrash, enabled = !state.working)
            }
        } else {
            AlbumTopBar(state.album, state.working, actions)
        }
        state.actionFailure?.let { FailureRow(it, actions.onDismissFailure) }
        if (state.trashNotMoved > 0) TrashFailureRow(state.trashNotMoved, actions.onDismissTrashFailure)
        if (state.loadFailure == AlbumFailure.NotFound) {
            Message(stringResource(R.string.album_gone_title), stringResource(R.string.album_gone_body))
        } else {
            TimelineGrid(
                rows = rows,
                serverAddress = state.serverAddress,
                imageLoader = imageLoader,
                refreshGeneration = refreshGeneration,
                selected = selected,
                onRefresh = actions.onRefresh,
                onOpen = actions.onOpenMedia,
                onToggleSelect = actions.onToggleSelect,
                empty = { Message(stringResource(R.string.album_empty_title), stringResource(R.string.album_empty_body)) },
                errorTitle = R.string.album_load_error_title,
            )
        }
    }
}

@Composable
private fun AlbumTopBar(
    album: AlbumSummary?,
    working: Boolean,
    actions: AlbumDetailActions,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = actions.onBack) {
            Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.album_back))
        }
        Column(Modifier.weight(1f)) {
            Text(
                album?.name ?: stringResource(R.string.title_album_detail),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            album?.let {
                Text(
                    pluralStringResource(R.plurals.albums_item_count, it.mediaCount, it.mediaCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (album != null) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(painterResource(R.drawable.ic_more), contentDescription = stringResource(R.string.album_menu))
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = FotobunkerTheme.colors.surface,
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.album_rename_title)) },
                        enabled = !working,
                        onClick = {
                            menuOpen = false
                            actions.onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.album_delete)) },
                        enabled = !working,
                        onClick = {
                            menuOpen = false
                            actions.onDelete()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun FailureRow(
    failure: AlbumFailure,
    onDismiss: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(failure.messageRes()),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.album_dismiss), color = FotobunkerTheme.colors.accent) }
    }
}
