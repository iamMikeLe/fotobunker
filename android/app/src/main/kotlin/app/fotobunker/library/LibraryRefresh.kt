package app.fotobunker.library

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/** Lets one screen say that what another shows is out of date, such as after an item is restored from the trash. */
@Singleton
class LibraryRefresh
    @Inject
    constructor() {
        private val mutableVersion = MutableStateFlow(0)
        private val mutableDeleted = MutableSharedFlow<List<String>>(extraBufferCapacity = 16)

        /** Goes up on every [request]; the library refreshes when the number differs from the one it last saw. */
        val version: StateFlow<Int> = mutableVersion.asStateFlow()

        /** The ids of items moved to the trash from another screen; the library hides them without reloading. */
        val deleted: SharedFlow<List<String>> = mutableDeleted.asSharedFlow()

        fun request() = mutableVersion.update { it + 1 }

        /** Items were moved to the trash from a screen other than the library. */
        fun itemsDeleted(ids: List<String>) {
            mutableDeleted.tryEmit(ids)
        }

        /** An item was moved to the trash from a screen other than the library. */
        fun itemDeleted(id: String) = itemsDeleted(listOf(id))
    }
