package app.fotobunker.library

import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.serialization.SerializationException
import java.io.IOException

/** Pages `GET /media`, newest first, using the opaque cursor each page hands back. */
class TimelinePagingSource(
    private val repository: TimelineRepository,
) : PagingSource<String, TimelineItem>() {
    override suspend fun load(params: LoadParams<String>): LoadResult<String, TimelineItem> =
        try {
            val page = repository.page(params.key, params.loadSize)
            LoadResult.Page(page.items, prevKey = null, nextKey = page.nextCursor)
        } catch (error: IOException) {
            LoadResult.Error(error)
        } catch (error: SerializationException) {
            LoadResult.Error(error)
        }

    // Refresh always starts from the newest item.
    override fun getRefreshKey(state: PagingState<String, TimelineItem>): String? = null
}
