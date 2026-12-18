package app.fotobunker.library

import coil3.ImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Forgets every cached thumbnail, so the next person to sign in on this phone never sees the last one's photos. */
@Singleton
class ThumbnailCache
    @Inject
    constructor(
        @ThumbnailImages private val imageLoader: ImageLoader,
    ) {
        suspend fun clear() {
            imageLoader.memoryCache?.clear()
            withContext(Dispatchers.IO) { imageLoader.diskCache?.clear() }
        }
    }
