package app.fotobunker.library

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/** Lets another screen say the timeline is out of date, such as after an item is restored from the trash. */
@Singleton
class LibraryRefresh
    @Inject
    constructor() {
        private val mutableVersion = MutableStateFlow(0)

        /** Goes up on every [request]; the library refreshes when the number differs from the one it last saw. */
        val version: StateFlow<Int> = mutableVersion.asStateFlow()

        fun request() = mutableVersion.update { it + 1 }
    }
