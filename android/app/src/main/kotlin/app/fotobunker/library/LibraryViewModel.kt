package app.fotobunker.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.insertSeparators
import androidx.paging.map
import coil3.ImageLoader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.ZoneId
import javax.inject.Inject

data class LibraryUiState(
    /** Null until the first answer, and after a failed one; the card is then left out. */
    val storage: StorageSummary? = null,
    /** Where thumbnails come from; null until the sign-in is read. */
    val serverAddress: String? = null,
)

@HiltViewModel
class LibraryViewModel
    @Inject
    constructor(
        private val repository: TimelineRepository,
        libraryRefresh: LibraryRefresh,
        @ThumbnailImages val imageLoader: ImageLoader,
    ) : ViewModel() {
        val refreshVersion: StateFlow<Int> = libraryRefresh.version
        private val mutableState = MutableStateFlow(LibraryUiState())
        val state: StateFlow<LibraryUiState> = mutableState.asStateFlow()

        val rows: Flow<PagingData<TimelineRow>> =
            Pager(
                PagingConfig(
                    pageSize = PAGE_SIZE,
                    initialLoadSize = PAGE_SIZE * 2,
                    prefetchDistance = PAGE_SIZE / 2,
                    enablePlaceholders = false,
                ),
            ) {
                TimelinePagingSource(repository)
            }.flow
                .map { data ->
                    val phoneZone = ZoneId.systemDefault()
                    data
                        .map<TimelineItem, TimelineRow> { TimelineRow.Tile(it) }
                        .insertSeparators { before, after ->
                            val header =
                                monthHeaderBetween((before as? TimelineRow.Tile)?.item, (after as? TimelineRow.Tile)?.item, phoneZone)
                            header?.let { TimelineRow.Header(it) }
                        }
                }.cachedIn(viewModelScope)

        init {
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
