package app.fotobunker.albums

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.fotobunker.R
import app.fotobunker.library.Loading
import app.fotobunker.theme.FotobunkerTheme

/** Pick an album (or make one) for the selected photos. Calls [onAdded] once the server has them. */
@Composable
fun AddToAlbumDialog(
    mediaIds: List<String>,
    onDismiss: () -> Unit,
    onAdded: () -> Unit,
    viewModel: AddToAlbumViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var naming by rememberSaveable { mutableStateOf(false) }
    // After a rotation the view model still has the list and any add in progress, so only the first open loads.
    LaunchedEffect(Unit) { if (state.albums == null) viewModel.load() }
    // The outcomes live in the view model, so a rotation during the network call cannot lose them.
    LaunchedEffect(state.createdAlbumId) { if (state.createdAlbumId != null) naming = false }
    LaunchedEffect(state.added) {
        if (state.added) {
            viewModel.reset()
            onAdded()
        }
    }
    val close = {
        viewModel.reset()
        onDismiss()
    }
    if (naming) {
        AlbumNameDialog(
            title = R.string.album_create_title,
            confirmLabel = R.string.album_create_confirm,
            initialName = "",
            failure = state.addFailure,
            working = state.working,
            onConfirm = { name -> viewModel.createAndAdd(name, mediaIds) },
            onDismiss = {
                viewModel.clearFailure()
                naming = false
            },
        )
        return
    }
    val colors = FotobunkerTheme.colors
    AlertDialog(
        onDismissRequest = { if (!state.working) close() },
        containerColor = colors.surface,
        title = { Text(stringResource(R.string.album_add_title)) },
        text = {
            Column {
                state.addFailure?.let {
                    Text(
                        stringResource(it.messageRes()),
                        Modifier.padding(bottom = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                val albums = state.albums
                when {
                    state.working -> Loading(stringResource(R.string.album_add_adding))
                    albums == null && state.loadFailure != null -> {
                        Text(
                            stringResource(state.loadFailure?.messageRes() ?: R.string.album_failure_server),
                            color = MaterialTheme.colorScheme.error,
                        )
                        TextButton(onClick = viewModel::load, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.album_add_retry), color = colors.accent)
                        }
                    }
                    albums == null -> Loading()
                    else ->
                        AlbumChoices(
                            albums,
                            canCreate = state.createdAlbumId == null,
                            onNew = { naming = true },
                            onPick = { viewModel.add(it.id, mediaIds) },
                        )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = close, enabled = !state.working, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.album_cancel), color = colors.accent)
            }
        },
    )
}

@Composable
private fun AlbumChoices(
    albums: List<AlbumSummary>,
    canCreate: Boolean,
    onNew: () -> Unit,
    onPick: (AlbumSummary) -> Unit,
) {
    val colors = FotobunkerTheme.colors
    LazyColumn(Modifier.fillMaxWidth()) {
        // Once "New album" has made one, the choice to make another would only invite a duplicate.
        if (canCreate) {
            item {
                ChoiceRow(onClick = onNew) {
                    Icon(
                        painterResource(R.drawable.ic_add),
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(stringResource(R.string.albums_new), style = MaterialTheme.typography.titleSmall, color = colors.accent)
                }
                HorizontalDivider(color = colors.divider)
            }
        }
        items(albums, key = { it.id }) { album ->
            ChoiceRow(onClick = { onPick(album) }) {
                Column(Modifier.weight(1f)) {
                    Text(album.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        pluralStringResource(R.plurals.albums_item_count, album.mediaCount, album.mediaCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChoiceRow(
    onClick: () -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
