package app.fotobunker.albums

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.fotobunker.R
import app.fotobunker.library.ErrorState
import app.fotobunker.library.Loading
import app.fotobunker.library.Message
import app.fotobunker.library.fullWidth
import app.fotobunker.theme.FotobunkerTheme
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlin.math.absoluteValue

/** The Albums tab: a grid of album covers with their names and counts. State comes in, events go out. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AlbumsScreen(
    state: AlbumsUiState,
    imageLoader: ImageLoader,
    onOpen: (albumId: String) -> Unit,
    onNewAlbum: () -> Unit,
    onRefresh: () -> Unit,
) {
    val colors = FotobunkerTheme.colors
    val albums = state.albums
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        FlowRow(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.title_albums),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            OutlinedButton(
                onClick = onNewAlbum,
                modifier = Modifier.heightIn(min = 48.dp),
                border = BorderStroke(1.dp, colors.borderStrong),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.surface, contentColor = colors.text),
            ) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.albums_new), Modifier.padding(start = 6.dp))
            }
        }
        PullToRefreshBox(isRefreshing = state.refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 150.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                when {
                    albums == null && state.loadFailure != null ->
                        fullWidth {
                            ErrorState(
                                onRetry = onRefresh,
                                title = R.string.albums_error_title,
                                body = R.string.albums_error_body,
                            )
                        }
                    albums == null -> fullWidth { Loading() }
                    else -> {
                        if (state.loadFailure != null) {
                            fullWidth { ErrorState(onRetry = onRefresh, title = R.string.albums_error_title, compact = true) }
                        }
                        if (albums.isEmpty()) {
                            fullWidth { Message(stringResource(R.string.albums_empty_title), stringResource(R.string.albums_empty_body)) }
                        }
                        items(
                            albums,
                            key = { it.id },
                        ) { album -> AlbumCard(album, state.serverAddress, imageLoader, onOpen = { onOpen(album.id) }) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumCard(
    album: AlbumSummary,
    serverAddress: String?,
    imageLoader: ImageLoader,
    onOpen: () -> Unit,
) {
    Column(
        Modifier.clip(FotobunkerTheme.cardShape).clickable(role = Role.Button, onClick = onOpen),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AlbumCover(album, serverAddress, imageLoader)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(album.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
            Text(
                pluralStringResource(R.plurals.albums_item_count, album.mediaCount, album.mediaCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The cover photo, or a plain tile with a folder when the album has none (or its thumbnail can't load). */
@Composable
private fun AlbumCover(
    album: AlbumSummary,
    serverAddress: String?,
    imageLoader: ImageLoader,
) {
    val colors = FotobunkerTheme.colors
    val context = LocalContext.current
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(FotobunkerTheme.cardShape)
            .background(colors.tiles[album.id.hashCode().absoluteValue % colors.tiles.size]),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(R.drawable.ic_albums), contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(32.dp))
        if (album.coverMediaId != null && serverAddress != null) {
            AsyncImage(
                model = ImageRequest.Builder(context).data("$serverAddress/api/v1/media/${album.coverMediaId}/thumb").build(),
                contentDescription = null,
                imageLoader = imageLoader,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}
