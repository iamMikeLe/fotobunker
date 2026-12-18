package app.fotobunker.albums

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.fotobunker.library.ThumbnailImages
import coil3.ImageLoader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AlbumsUiState(
    /** Null until the first answer. After a failed refresh the last list stays. */
    val albums: List<AlbumSummary>? = null,
    val serverAddress: String? = null,
    val loadFailure: AlbumFailure? = null,
    /** A pull to refresh is under way. */
    val refreshing: Boolean = false,
    val creating: Boolean = false,
    val createFailure: AlbumFailure? = null,
)

@HiltViewModel
class AlbumsViewModel
    @Inject
    constructor(
        private val repository: AlbumsRepository,
        @ThumbnailImages val imageLoader: ImageLoader,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(AlbumsUiState())
        val state: StateFlow<AlbumsUiState> = mutableState.asStateFlow()

        /** Reloads the list; [pulled] shows the pull-to-refresh spinner while it runs. */
        fun refresh(pulled: Boolean = false) {
            if (pulled) mutableState.update { it.copy(refreshing = true) }
            viewModelScope.launch {
                val address = albumCall { repository.serverAddress() }
                val albums = albumCall { repository.list() }
                mutableState.update {
                    it.copy(
                        albums = albums.getOrNull() ?: it.albums,
                        serverAddress = address.getOrNull() ?: it.serverAddress,
                        loadFailure = albums.exceptionOrNull()?.let(::albumFailure),
                        refreshing = false,
                    )
                }
            }
        }

        /** Creates the album, then calls [onCreated] so the dialog can close. A failure stays in the state for the dialog. */
        fun create(
            name: String,
            onCreated: () -> Unit,
        ) {
            mutableState.update { it.copy(creating = true, createFailure = null) }
            viewModelScope.launch {
                val created = albumCall { repository.create(name) }
                mutableState.update {
                    it.copy(
                        creating = false,
                        createFailure = created.exceptionOrNull()?.let(::albumFailure),
                        albums = created.getOrNull()?.let { album -> listOf(album) + it.albums.orEmpty() } ?: it.albums,
                    )
                }
                if (created.isSuccess) onCreated()
            }
        }

        fun clearCreateFailure() = mutableState.update { it.copy(createFailure = null) }
    }
