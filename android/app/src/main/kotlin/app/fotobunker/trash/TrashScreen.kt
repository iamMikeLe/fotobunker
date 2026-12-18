package app.fotobunker.trash

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import app.fotobunker.R
import app.fotobunker.library.Thumbnail
import app.fotobunker.settings.BackHeader
import app.fotobunker.theme.FotobunkerTheme
import coil3.ImageLoader
import java.time.Instant

/** The items deleted in the last 30 days, each with the days left before it is removed and a way to bring it back. */
@Composable
fun TrashScreen(
    items: LazyPagingItems<TrashItem>,
    state: TrashUiState,
    imageLoader: ImageLoader,
    now: Instant,
    onBack: () -> Unit,
    onRestore: (String) -> Unit,
    onRetry: () -> Unit,
) {
    val refresh = items.loadState.refresh
    LazyColumn(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding =
            androidx.compose.foundation.layout
                .PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { BackHeader(stringResource(R.string.title_trash), onBack) }
        item {
            Text(
                stringResource(R.string.trash_explanation),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.restoreFailed) {
            item { Notice(stringResource(R.string.trash_restore_failed)) }
        }
        when {
            refresh is LoadState.Error && items.itemCount == 0 -> item { Failure(onRetry) }
            refresh is LoadState.Loading && items.itemCount == 0 -> item { Loading() }
            refresh is LoadState.NotLoading && items.itemCount == 0 -> item { Notice(stringResource(R.string.trash_empty)) }
            else ->
                items(items.itemCount, key = items.itemKey { it.item.id }) { index ->
                    items[index]?.let { TrashRow(it, state, imageLoader, now, onRestore) }
                }
        }
        if (items.loadState.append is LoadState.Loading) item { Loading() }
        if (items.loadState.append is LoadState.Error) item { Failure(items::retry) }
    }
}

@Composable
private fun TrashRow(
    entry: TrashItem,
    state: TrashUiState,
    imageLoader: ImageLoader,
    now: Instant,
    onRestore: (String) -> Unit,
) {
    val days = daysLeftInTrash(entry.deletedAt, now)
    Row(
        Modifier
            .fillMaxWidth()
            .background(FotobunkerTheme.colors.surface, FotobunkerTheme.cardShape)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Only the Restore button restores; the picture is just a picture here.
        Thumbnail(entry.item, state.serverAddress, imageLoader, refreshGeneration = 0, onOpen = null, modifier = Modifier.width(72.dp))
        Column(Modifier.weight(1f)) {
            Text(
                pluralStringResource(R.plurals.trash_days_left, days, days),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        TextButton(onClick = { onRestore(entry.item.id) }, Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.trash_restore), color = FotobunkerTheme.colors.accent)
        }
    }
}

@Composable
private fun Loading() {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = FotobunkerTheme.colors.accent)
    }
}

@Composable
private fun Notice(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(vertical = 16.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun Failure(onRetry: () -> Unit) {
    val colors = FotobunkerTheme.colors
    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.trash_error),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Button(
            onClick = onRetry,
            Modifier.heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
        ) {
            Text(stringResource(R.string.library_retry))
        }
    }
}
