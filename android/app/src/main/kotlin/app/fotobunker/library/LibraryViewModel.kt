package app.fotobunker.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.filter
import coil3.ImageLoader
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
import java.io.IOException
import javax.inject.Inject

data class LibraryUiState(
    /** Null until the first answer, and after a failed one; the card is then left out. */
    val storage: StorageSummary? = null,
    /** Where thumbnails come from; null until the sign-in is read. */
    val serverAddress: String? = null,
    /** Moving the selection to the trash is under way. */
    val trashing: Boolean = false,
    /** How many photos the last move to the trash left behind; 0 when it went through. */
    val trashNotMoved: Int = 0,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LibraryViewModel
    @Inject
    constructor(
        private val repository: TimelineRepository,
        private val libraryRefresh: LibraryRefresh,
        @ThumbnailImages val imageLoader: ImageLoader,
        savedStateHandle: SavedStateHandle,
    ) : ViewModel() {
        val refreshVersion: StateFlow<Int> = libraryRefresh.version

        /** The photos picked for an album; kept across rotation, cleared once they are added. */
        val selection = TimelineSelection(savedStateHandle)

        private val mutableState = MutableStateFlow(LibraryUiState())
        val state: StateFlow<LibraryUiState> = mutableState.asStateFlow()

        // Ids moved to the trash since the list was last loaded; a fresh load comes from the server without them.
        private var removedIds = MutableStateFlow<Set<String>>(emptySet())

        private val pagedItems: Flow<PagingData<TimelineItem>> =
            Pager(
                PagingConfig(
                    pageSize = PAGE_SIZE,
                    initialLoadSize = PAGE_SIZE * 2,
                    prefetchDistance = PAGE_SIZE / 2,
                    enablePlaceholders = false,
                ),
            ) {
                TimelinePagingSource(repository)
            }.flow.cachedIn(viewModelScope)

        /** The timeline the grid and the viewer both page through, minus what was just moved to the trash. */
        val items: Flow<PagingData<TimelineItem>> =
            pagedItems
                .flatMapLatest { data ->
                    val removed = MutableStateFlow<Set<String>>(emptySet()).also { removedIds = it }
                    removed.map { ids -> data.filter { it.id !in ids } }
                }.cachedIn(viewModelScope)

        val rows: Flow<PagingData<TimelineRow>> = items.map { it.withMonthHeaders() }.cachedIn(viewModelScope)

        /** An item was moved to the trash from the viewer: the grid drops it at once, the storage card is read again. */
        fun itemDeleted(id: String) = itemsDeleted(listOf(id))

        private fun itemsDeleted(ids: List<String>) {
            removedIds.update { it + ids }
            selection.removeAll(ids)
            refreshStorage()
        }

        /** Moves the selected photos to the trash. The ones the server could not move stay selected. */
        fun trashSelection() {
            if (mutableState.value.trashing) return
            val ids = selection.ids.value.toList()
            if (ids.isEmpty()) return
            mutableState.update { it.copy(trashing = true, trashNotMoved = 0) }
            viewModelScope.launch {
                var notMoved = ids.size
                try {
                    val outcome = repository.moveToTrash(ids)
                    notMoved = outcome.notMoved.size
                    if (outcome.moved.isNotEmpty()) itemsDeleted(outcome.moved)
                } finally {
                    mutableState.update { it.copy(trashing = false, trashNotMoved = notMoved) }
                }
            }
        }

        fun clearTrashFailure() = mutableState.update { it.copy(trashNotMoved = 0) }

        init {
            // Deleted from an album: hide it and drop it from the selection, without reloading from the newest photo.
            viewModelScope.launch { libraryRefresh.deleted.collect(::itemsDeleted) }
            viewModelScope.launch {
                val address =
                    try {
                        repository.serverAddress()
                    } catch (_: IOException) {
                        null
                    }
                mutableState.update { it.copy(serverAddress = address) }
            }
            refreshStorage()
        }

        fun refreshStorage() {
            viewModelScope.launch {
                val storage =
                    try {
                        repository.storage()
                    } catch (_: IOException) {
                        null
                    }
                // A failed refresh keeps the last numbers rather than hiding them.
                mutableState.update { it.copy(storage = storage ?: it.storage) }
            }
        }

        private companion object {
            const val PAGE_SIZE = 60
        }
    }
