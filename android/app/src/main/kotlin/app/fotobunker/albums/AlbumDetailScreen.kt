package app.fotobunker.albums

import androidx.compose.runtime.Composable
import app.fotobunker.R
import app.fotobunker.navigation.PlaceholderScreen

/** Placeholder until the album detail is built; [albumId] is the album to show. */
@Composable
fun AlbumDetailScreen(albumId: String) {
    PlaceholderScreen(R.string.title_album_detail, detail = albumId)
}
