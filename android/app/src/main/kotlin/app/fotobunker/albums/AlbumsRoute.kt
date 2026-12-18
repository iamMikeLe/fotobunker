package app.fotobunker.albums

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.fotobunker.R

/** Connects the Albums tab to its view model and the create dialog. */
@Composable
fun AlbumsRoute(
    onOpen: (albumId: String) -> Unit,
    viewModel: AlbumsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }
    // Counts change while someone adds photos or opens an album, so the list reloads whenever the tab comes back.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    AlbumsScreen(
        state = state,
        imageLoader = viewModel.imageLoader,
        onOpen = onOpen,
        onNewAlbum = {
            viewModel.clearCreateFailure()
            creating = true
        },
        onRefresh = { viewModel.refresh(pulled = true) },
    )
    if (creating) {
        AlbumNameDialog(
            title = R.string.album_create_title,
            confirmLabel = R.string.album_create_confirm,
            initialName = "",
            failure = state.createFailure,
            working = state.creating,
            onConfirm = { name -> viewModel.create(name) { creating = false } },
            onDismiss = { creating = false },
        )
    }
}
