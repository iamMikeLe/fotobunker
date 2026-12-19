package app.fotobunker.library

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/** Lets one screen say that what another shows is out of date, such as after an item is moved to or restored from the trash. */
@Singleton
class LibraryRefresh
    @Inject
    constructor() {
        private val mutableVersion = MutableStateFlow(0)
        private val mutableAlbumsVersion = MutableStateFlow(0)

        /** Goes up on every [request]; the library refreshes when the number differs from the one it last saw. */
        val version: StateFlow<Int> = mutableVersion.asStateFlow()

        /** Goes up whenever the photos in an album may have changed; an open album reads itself again. */
        val albumsVersion: StateFlow<Int> = mutableAlbumsVersion.asStateFlow()

        /** The library grid is out of date. */
        fun request() = mutableVersion.update { it + 1 }

        /** The albums are out of date; the library already knows. */
        fun requestAlbums() = mutableAlbumsVersion.update { it + 1 }
    }
