package app.fotobunker.trash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.filter
import app.fotobunker.api.ApiClientFactory
import app.fotobunker.library.LibraryRefresh
import app.fotobunker.library.LibraryRequestException
import app.fotobunker.library.ThumbnailImages
import app.fotobunker.session.AuthenticatedApi
import app.fotobunker.session.SessionStore
import coil3.ImageLoader
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

data class TrashUiState(
    /** Where thumbnails come from; null until the sign-in is read. */
    val serverAddress: String? = null,
    /** The last restore failed for a reason that a retry may fix; shown until the next try works. */
    val restoreFailed: Boolean = false,
    /** Items restored in this visit; they are left out of the list until the server stops listing them. */
    val restoredIds: Set<String> = emptySet(),
)

@HiltViewModel
class TrashViewModel
    @Inject
    constructor(
        private val repository: TrashRepository,
        private val libraryRefresh: LibraryRefresh,
        @ThumbnailImages val imageLoader: ImageLoader,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(TrashUiState())
        val state: StateFlow<TrashUiState> = mutableState.asStateFlow()

        // Restored items disappear from the list at once; the server no longer lists them on the next refresh.
        val items: Flow<PagingData<TrashItem>> =
            combine(
                Pager(PagingConfig(pageSize = PAGE_SIZE, enablePlaceholders = false)) { TrashPagingSource(repository) }.flow.cachedIn(
                    viewModelScope,
                ),
                mutableState.map { it.restoredIds }.distinctUntilChanged(),
            ) { data, ids -> data.filter { it.item.id !in ids } }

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
        }

        fun restore(id: String) {
            viewModelScope.launch {
                try {
                    repository.restore(id)
                    libraryRefresh.request()
                    libraryRefresh.requestAlbums()
                    mutableState.update { it.copy(restoreFailed = false, restoredIds = it.restoredIds + id) }
                } catch (error: LibraryRequestException) {
                    // 404: it was already restored or removed; either way it is not in the trash any more.
                    val gone = error.statusCode == NOT_FOUND
                    mutableState.update { it.copy(restoreFailed = !gone, restoredIds = if (gone) it.restoredIds + id else it.restoredIds) }
                } catch (_: IOException) {
                    mutableState.update { it.copy(restoreFailed = true) }
                }
            }
        }

        private companion object {
            const val PAGE_SIZE = 60
            const val NOT_FOUND = 404
        }
    }

@Module
@InstallIn(SingletonComponent::class)
object TrashModule {
    @Provides
    @Singleton
    fun provideTrashRepository(
        @AuthenticatedApi factory: ApiClientFactory,
        store: SessionStore,
    ): TrashRepository = TrashRepository(factory, store)
}
