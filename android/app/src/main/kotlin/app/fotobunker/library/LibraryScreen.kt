package app.fotobunker.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import app.fotobunker.R
import app.fotobunker.theme.FotobunkerTheme
import coil3.ImageLoader
import java.util.Locale

/** The timeline: storage card, then photos and videos in a grid under month headers. State comes in, events go out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    rows: LazyPagingItems<TimelineRow>,
    state: LibraryUiState,
    imageLoader: ImageLoader,
    refreshGeneration: Int,
    onRefresh: () -> Unit,
    onOpen: (mediaId: String) -> Unit,
) {
    val refresh = rows.loadState.refresh
    val locale = LocalConfiguration.current.locales[0]
    PullToRefreshBox(
        isRefreshing = refresh is LoadState.Loading && rows.itemCount > 0,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 96.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding =
                androidx.compose.foundation.layout
                    .PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            fullWidth {
                Text(
                    stringResource(R.string.title_library),
                    modifier = Modifier.padding(top = 20.dp, bottom = 12.dp).semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            state.storage?.let { storage -> fullWidth { StorageCard(storage, Modifier.padding(bottom = 12.dp)) } }
            when {
                refresh is LoadState.Error && rows.itemCount == 0 -> fullWidth { ErrorState(onRetry = rows::retry) }
                refresh is LoadState.Loading && rows.itemCount == 0 -> fullWidth { Loading() }
                refresh is LoadState.NotLoading && rows.itemCount == 0 -> fullWidth { EmptyState() }
                else -> {
                    // The pages already loaded stay on screen when a refresh fails; say so and offer a retry.
                    if (refresh is LoadState.Error) fullWidth { ErrorState(onRetry = rows::retry, compact = true) }
                    timeline(rows, state, imageLoader, locale, refreshGeneration, onOpen)
                }
            }
        }
    }
}

private fun LazyGridScope.fullWidth(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

private fun LazyGridScope.timeline(
    rows: LazyPagingItems<TimelineRow>,
    state: LibraryUiState,
    imageLoader: ImageLoader,
    locale: Locale,
    refreshGeneration: Int,
    onOpen: (String) -> Unit,
) {
    items(
        count = rows.itemCount,
        key = rows.itemKey { it.key },
        span = { index -> GridItemSpan(if (rows.peek(index) is TimelineRow.Header) maxLineSpan else 1) },
    ) { index ->
        when (val row = rows[index]) {
            is TimelineRow.Header ->
                Text(
                    formatMonth(row.header.month, locale),
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            is TimelineRow.Tile ->
                Thumbnail(
                    row.item,
                    state.serverAddress,
                    imageLoader,
                    refreshGeneration,
                    onOpen = { onOpen(row.item.id) },
                )
            null -> Unit
        }
    }
    when (rows.loadState.append) {
        is LoadState.Loading -> fullWidth { Loading(stringResource(R.string.library_loading_more)) }
        is LoadState.Error -> fullWidth { ErrorState(onRetry = rows::retry, compact = true) }
        is LoadState.NotLoading -> Unit
    }
}

@Composable
private fun Loading(description: String? = null) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = FotobunkerTheme.colors.accent)
        description?.let { Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun EmptyState() {
    Message(stringResource(R.string.library_empty_title), stringResource(R.string.library_empty_body))
}

@Composable
private fun ErrorState(
    onRetry: () -> Unit,
    compact: Boolean = false,
) {
    val colors = FotobunkerTheme.colors
    Message(stringResource(R.string.library_error_title), if (compact) null else stringResource(R.string.library_error_body)) {
        Button(
            onClick = onRetry,
            modifier = Modifier.heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
        ) { Text(stringResource(R.string.library_retry)) }
    }
}

@Composable
private fun Message(
    title: String,
    body: String?,
    action: @Composable () -> Unit = {},
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        body?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        action()
    }
}
