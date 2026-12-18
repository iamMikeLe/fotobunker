package app.fotobunker.trash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.filter
import app.fotobunker.api.ApiClientFactory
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

data class TrashUiState(
    /** Where thumbnails come from; null until the sign-in is read. */
    val serverAddress: String? = null,
    /** The status of the last restore that failed, or null; shown until the next try. */
    val restoreFailed: Boolean = false,
)

@HiltViewModel
class TrashViewModel
    @Inject
    constructor(
        private val repository: TrashRepository,
        @ThumbnailImages val imageLoader: ImageLoader,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(TrashUiState())
        val state: StateFlow<TrashUiState> = mutableState.asStateFlow()
        private val restored = MutableStateFlow(emptySet<String>())

        // Restored items disappear from the list at once; the server no longer lists them on the next refresh.
        val items: Flow<PagingData<TrashItem>> =
            combine(
                Pager(PagingConfig(pageSize = PAGE_SIZE, enablePlaceholders = false)) { TrashPagingSource(repository) }.flow.cachedIn(
                    viewModelScope,
                ),
                restored,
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
                    restored.update { it + id }
                    mutableState.update { it.copy(restoreFailed = false) }
                } catch (error: LibraryRequestException) {
                    // 404: it was already restored or removed; either way it is not in the trash any more.
                    if (error.statusCode == NOT_FOUND) restored.update { it + id }
                    mutableState.update { it.copy(restoreFailed = error.statusCode != NOT_FOUND) }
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
