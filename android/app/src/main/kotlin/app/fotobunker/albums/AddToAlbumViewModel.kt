package app.fotobunker.albums

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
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
    /** The album made by "New album"; the screen leaves the naming step when it appears. */
    val createdAlbumId: String? = null,
    /** The photos are in the album; the screen closes the dialog and then resets. */
    val added: Boolean = false,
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

        private var loadJob: Job? = null

        /** Starts over, so the next time the dialog opens it shows a fresh list and no old outcome or failure. */
        fun reset() {
            loadJob?.cancel()
            mutableState.update { AddToAlbumUiState() }
        }

        fun load() {
            mutableState.update { it.copy(loadFailure = null) }
            loadJob?.cancel()
            loadJob =
                viewModelScope.launch {
                    val albums = albumCall { repository.list() }
                    mutableState.update {
                        it.copy(
                            albums = albums.getOrNull(),
                            loadFailure = albums.exceptionOrNull()?.let(::albumFailure),
                        )
                    }
                }
        }

        /** Adds [mediaIds] to the album; [AddToAlbumUiState.added] turns true once the server has them, a failure stays in the state. */
        fun add(
            albumId: String,
            mediaIds: List<String>,
        ) {
            mutableState.update { it.copy(working = true, addFailure = null) }
            viewModelScope.launch {
                val added = albumCall { repository.addMedia(albumId, mediaIds) }
                val failure = added.exceptionOrNull()?.let(::albumFailure)
                mutableState.update { it.copy(working = false, added = added.isSuccess, addFailure = failure) }
            }
        }

        /**
         * Makes the album, then adds the photos to it. Once the album exists ([AddToAlbumUiState.createdAlbumId]) a second
         * call only adds, so a retry after a failed add, even from a screen recreated by a rotation, never makes another album.
         */
        fun createAndAdd(
            name: String,
            mediaIds: List<String>,
        ) {
            state.value.createdAlbumId?.let { return add(it, mediaIds) }
            mutableState.update { it.copy(working = true, addFailure = null) }
            viewModelScope.launch {
                val created = albumCall { repository.create(name) }
                val album = created.getOrNull()
                if (album == null) {
                    mutableState.update { it.copy(working = false, addFailure = created.exceptionOrNull()?.let(::albumFailure)) }
                    return@launch
                }
                mutableState.update {
                    it.copy(
                        albums =
                            listOf(album) +
                                it.albums.orEmpty().filter { other ->
                                    other.id != album.id
                                },
                        createdAlbumId = album.id,
                    )
                }
                add(album.id, mediaIds)
            }
        }

        fun clearFailure() = mutableState.update { it.copy(addFailure = null) }
    }
