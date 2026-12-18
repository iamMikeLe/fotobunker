package app.fotobunker.library

import androidx.annotation.StringRes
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

/** The grid of photos under month headers, with pull to refresh, loading, empty and error states. Used by the library and albums. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineGrid(
    rows: LazyPagingItems<TimelineRow>,
    serverAddress: String?,
    imageLoader: ImageLoader,
    refreshGeneration: Int,
    selected: Set<String>,
    onRefresh: () -> Unit,
    onOpen: (mediaId: String) -> Unit,
    onToggleSelect: (mediaId: String) -> Unit,
    empty: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    @StringRes errorTitle: Int = R.string.library_error_title,
    header: LazyGridScope.() -> Unit = {},
) {
    val refresh = rows.loadState.refresh
    val locale = LocalConfiguration.current.locales[0]
    PullToRefreshBox(
        isRefreshing = refresh is LoadState.Loading && rows.itemCount > 0,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 96.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            header()
            when {
                refresh is LoadState.Error && rows.itemCount == 0 -> fullWidth { ErrorState(onRetry = onRefresh, title = errorTitle) }
                refresh is LoadState.Loading && rows.itemCount == 0 -> fullWidth { Loading() }
                refresh is LoadState.NotLoading && rows.itemCount == 0 -> fullWidth { empty() }
                else -> {
                    // The pages already loaded stay on screen when a refresh fails; say so and offer a retry.
                    if (refresh is LoadState.Error) fullWidth { ErrorState(onRetry = onRefresh, title = errorTitle, compact = true) }
                    timeline(rows, serverAddress, imageLoader, locale, refreshGeneration, selected, onOpen, onToggleSelect, errorTitle)
                }
            }
        }
    }
}

fun LazyGridScope.fullWidth(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

private fun LazyGridScope.timeline(
    rows: LazyPagingItems<TimelineRow>,
    serverAddress: String?,
    imageLoader: ImageLoader,
    locale: Locale,
    refreshGeneration: Int,
    selected: Set<String>,
    onOpen: (String) -> Unit,
    onToggleSelect: (String) -> Unit,
    @StringRes errorTitle: Int,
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
                    serverAddress,
                    imageLoader,
                    refreshGeneration,
                    onOpen = { onOpen(row.item.id) },
                    selecting = selected.isNotEmpty(),
                    selected = row.item.id in selected,
                    onToggleSelect = { onToggleSelect(row.item.id) },
                )
            null -> Unit
        }
    }
    when (rows.loadState.append) {
        is LoadState.Loading -> fullWidth { Loading(stringResource(R.string.library_loading_more)) }
        is LoadState.Error -> fullWidth { ErrorState(onRetry = rows::retry, title = errorTitle, compact = true) }
        is LoadState.NotLoading -> Unit
    }
}

@Composable
fun Loading(description: String? = null) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = FotobunkerTheme.colors.accent)
        description?.let { Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
fun ErrorState(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    @StringRes title: Int = R.string.library_error_title,
    @StringRes body: Int = R.string.library_error_body,
    compact: Boolean = false,
) {
    val colors = FotobunkerTheme.colors
    Message(stringResource(title), if (compact) null else stringResource(body), modifier) {
        Button(
            onClick = onRetry,
            modifier = Modifier.heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
        ) { Text(stringResource(R.string.library_retry)) }
    }
}

/** A centred title with an optional line of explanation and an action. */
@Composable
fun Message(
    title: String,
    body: String?,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit = {},
) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 8.dp),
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
