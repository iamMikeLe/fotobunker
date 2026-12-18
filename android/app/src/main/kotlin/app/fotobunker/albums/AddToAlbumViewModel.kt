package app.fotobunker.albums

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AddToAlbumUiState(
    val albums: List<AlbumSummary>? = null,
    val loadFailure: AlbumFailure? = null,
    /** Creating the album or adding the photos is under way. */
    val working: Boolean = false,
    val addFailure: AlbumFailure? = null,
)

/** Behind the "Add to album" dialog: lists the albums, can make a new one, and adds the selected photos. */
@HiltViewModel
class AddToAlbumViewModel
    @Inject
    constructor(
        private val repository: AlbumsRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(AddToAlbumUiState())
        val state: StateFlow<AddToAlbumUiState> = mutableState.asStateFlow()

        /** Starts over, so the next time the dialog opens it shows a fresh list and no old failure. */
        fun reset() = mutableState.update { AddToAlbumUiState() }

        fun load() {
            mutableState.update { it.copy(loadFailure = null) }
            viewModelScope.launch {
                val albums = albumCall { repository.list() }
                mutableState.update { it.copy(albums = albums.getOrNull(), loadFailure = albums.exceptionOrNull()?.let(::albumFailure)) }
            }
        }

        /** Adds [mediaIds] to the album and calls [onAdded]; on a failure the dialog stays open with the reason. */
        fun add(
            albumId: String,
            mediaIds: List<String>,
            onAdded: () -> Unit,
        ) {
            mutableState.update { it.copy(working = true, addFailure = null) }
            viewModelScope.launch {
                val added = albumCall { repository.addMedia(albumId, mediaIds) }
                mutableState.update { it.copy(working = false, addFailure = added.exceptionOrNull()?.let(::albumFailure)) }
                if (added.isSuccess) onAdded()
            }
        }

        /**
         * Makes the album ([onCreated]), then adds the photos to it. If only the adding fails, the new album stays
         * first in the list, so a retry adds to it and never makes a second one.
         */
        fun createAndAdd(
            name: String,
            mediaIds: List<String>,
            onCreated: () -> Unit,
            onAdded: () -> Unit,
        ) {
            mutableState.update { it.copy(working = true, addFailure = null) }
            viewModelScope.launch {
                val created = albumCall { repository.create(name) }
                val album = created.getOrNull()
                if (album == null) {
                    mutableState.update { it.copy(working = false, addFailure = created.exceptionOrNull()?.let(::albumFailure)) }
                    return@launch
                }
                mutableState.update { it.copy(albums = listOf(album) + it.albums.orEmpty()) }
                onCreated()
                add(album.id, mediaIds, onAdded)
            }
        }

        fun clearFailure() = mutableState.update { it.copy(addFailure = null) }
    }
