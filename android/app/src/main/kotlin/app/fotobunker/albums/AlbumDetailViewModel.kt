package app.fotobunker.albums

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.filter
import app.fotobunker.library.LibraryRefresh
import app.fotobunker.library.ThumbnailImages
import app.fotobunker.library.TimelineItem
import app.fotobunker.library.TimelineRepository
import app.fotobunker.library.TimelineRow
import app.fotobunker.library.TimelineSelection
import app.fotobunker.library.withMonthHeaders
import coil3.ImageLoader
import dagger.Lazy
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AlbumDetailUiState(
    val album: AlbumSummary? = null,
    val serverAddress: String? = null,
    /** Why the album itself could not be read; NotFound means it was deleted elsewhere. */
    val loadFailure: AlbumFailure? = null,
    /** A rename, delete, remove or cover change is under way. */
    val working: Boolean = false,
    val actionFailure: AlbumFailure? = null,
    val deleted: Boolean = false,
    /** A rename went through; the screen closes its dialog and calls [AlbumDetailViewModel.renameHandled]. */
    val renamed: Boolean = false,
    /** How many photos the last move to the trash left behind; 0 when it went through. */
    val trashNotMoved: Int = 0,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AlbumDetailViewModel
    @Inject
    constructor(
        savedStateHandle: SavedStateHandle,
        private val repository: AlbumsRepository,
        private val libraryRefresh: LibraryRefresh,
        private val timelineRepository: TimelineRepository,
        @ThumbnailImages private val thumbnailLoader: Lazy<ImageLoader>,
    ) : ViewModel() {
        val imageLoader: ImageLoader get() = thumbnailLoader.get()

        // The navigation route stores its arguments under their property names.
        private val albumId: String = checkNotNull(savedStateHandle.get<String>("albumId")) { "The album route has no albumId" }
        private val mutableState = MutableStateFlow(AlbumDetailUiState())
        val state: StateFlow<AlbumDetailUiState> = mutableState.asStateFlow()

        /** The photos picked here, to remove them or to choose the cover. */
        val selection = TimelineSelection(savedStateHandle)

        // A new pager starts from the newest item again; it is how the grid reloads after a change.
        private val generation = MutableStateFlow(0)
        private val pagedItems: Flow<PagingData<TimelineItem>> =
            generation
                .flatMapLatest {
                    Pager(
                        PagingConfig(
                            pageSize = PAGE_SIZE,
                            initialLoadSize = PAGE_SIZE * 2,
                            prefetchDistance = PAGE_SIZE / 2,
                            enablePlaceholders = false,
                        ),
                    ) {
                        AlbumMediaPagingSource(repository, albumId)
                    }.flow
                }.cachedIn(viewModelScope)
        private var removedIds = MutableStateFlow<Set<String>>(emptySet())

        /** The album's photos the grid and the viewer both page through, minus what was just moved to the trash. */
        val items: Flow<PagingData<TimelineItem>> =
            pagedItems
                .flatMapLatest { data ->
                    val removed = MutableStateFlow<Set<String>>(emptySet()).also { removedIds = it }
                    removed.map { ids -> data.filter { it.id !in ids } }
                }.cachedIn(viewModelScope)

        val rows: Flow<PagingData<TimelineRow>> = items.map { it.withMonthHeaders() }.cachedIn(viewModelScope)

        /** An item was moved to the trash from the viewer: the grid drops it at once, the count and cover are read again, and the library is told. */
        fun itemDeleted(id: String) {
            removedIds.update { it + id }
            selection.remove(id)
            libraryRefresh.itemDeleted(id)
            refresh()
        }

        init {
            refresh()
        }

        fun refresh() {
            viewModelScope.launch {
                val address = albumCall { repository.serverAddress() }
                val album = albumCall { repository.get(albumId) }
                mutableState.update {
                    it.copy(
                        album = album.getOrNull() ?: it.album,
                        serverAddress = address.getOrNull() ?: it.serverAddress,
                        loadFailure = album.exceptionOrNull()?.let(::albumFailure),
                    )
                }
            }
        }

        fun rename(name: String) =
            change { mutableState.update { state -> state.copy(album = repository.rename(albumId, name), renamed = true) } }

        fun renameHandled() = mutableState.update { it.copy(renamed = false) }

        fun delete() =
            change {
                repository.delete(albumId)
                mutableState.update { it.copy(deleted = true) }
            }

        fun setCoverFromSelection() {
            val mediaId = selection.ids.value.singleOrNull() ?: return
            change(onSuccess = selection::clear) { mutableState.update { it.copy(album = repository.setCover(albumId, mediaId)) } }
        }

        fun removeSelection() {
            val ids = selection.ids.value.toList()
            change(onSuccess = selection::clear) {
                try {
                    ids.forEach { repository.removeMedia(albumId, it) }
                } finally {
                    // Some may have gone before a failure; show what is really in the album.
                    generation.update { it + 1 }
                    refresh()
                }
            }
        }

        /** Moves the selected photos to the trash, not only out of this album. The ones that failed stay selected. */
        fun trashSelection() {
            if (mutableState.value.working) return
            val ids = selection.ids.value.toList()
            if (ids.isEmpty()) return
            mutableState.update { it.copy(working = true, actionFailure = null, trashNotMoved = 0) }
            viewModelScope.launch {
                var notMoved = ids.size
                try {
                    val outcome = timelineRepository.moveToTrash(ids)
                    notMoved = outcome.notMoved.size
                    if (outcome.moved.isNotEmpty()) {
                        removedIds.update { it + outcome.moved }
                        selection.removeAll(outcome.moved)
                        libraryRefresh.itemsDeleted(outcome.moved)
                        refresh()
                    }
                } finally {
                    mutableState.update { it.copy(working = false, trashNotMoved = notMoved) }
                }
            }
        }

        fun clearTrashFailure() = mutableState.update { it.copy(trashNotMoved = 0) }

        fun clearActionFailure() = mutableState.update { it.copy(actionFailure = null) }

        private fun change(
            onSuccess: () -> Unit = {},
            action: suspend () -> Unit,
        ) {
            mutableState.update { it.copy(working = true, actionFailure = null) }
            viewModelScope.launch {
                val result = albumCall(action)
                mutableState.update { it.copy(working = false, actionFailure = result.exceptionOrNull()?.let(::albumFailure)) }
                if (result.isSuccess) onSuccess()
            }
        }

        private companion object {
            const val PAGE_SIZE = 60
        }
    }
