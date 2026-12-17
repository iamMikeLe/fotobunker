package app.fotobunker.viewer

import androidx.compose.runtime.Composable
import app.fotobunker.R
import app.fotobunker.navigation.PlaceholderScreen
import app.fotobunker.theme.ViewerTheme

/** Placeholder until the viewer is built; [mediaId] is the photo or video to show. The viewer is always dark. */
@Composable
fun ViewerScreen(mediaId: String) {
    ViewerTheme {
        PlaceholderScreen(R.string.title_viewer, detail = mediaId)
    }
}
