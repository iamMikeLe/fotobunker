package app.fotobunker.albums

import androidx.paging.PagingSource
import androidx.paging.PagingState
import app.fotobunker.library.TimelineItem
import kotlinx.serialization.SerializationException
import java.io.IOException

/** Pages `GET /albums/{id}/media`, newest first, the same way the timeline pages `/media`. */
class AlbumMediaPagingSource(
    private val repository: AlbumsRepository,
    private val albumId: String,
) : PagingSource<String, TimelineItem>() {
    override suspend fun load(params: LoadParams<String>): LoadResult<String, TimelineItem> =
        try {
            val page = repository.page(albumId, params.key, params.loadSize)
            LoadResult.Page(page.items, prevKey = null, nextKey = page.nextCursor)
        } catch (error: IOException) {
            LoadResult.Error(error)
        } catch (error: SerializationException) {
            LoadResult.Error(error)
        }

    override fun getRefreshKey(state: PagingState<String, TimelineItem>): String? = null
}
