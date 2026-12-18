package app.fotobunker.trash

import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.serialization.SerializationException
import java.io.IOException

/** Pages `GET /media/trash`, most recently deleted first, using the cursor each page hands back. */
class TrashPagingSource(
    private val repository: TrashRepository,
) : PagingSource<String, TrashItem>() {
    override suspend fun load(params: LoadParams<String>): LoadResult<String, TrashItem> =
        try {
            val page = repository.page(params.key, params.loadSize)
            LoadResult.Page(page.items, prevKey = null, nextKey = page.nextCursor)
        } catch (error: IOException) {
            LoadResult.Error(error)
        } catch (error: SerializationException) {
            LoadResult.Error(error)
        }

    override fun getRefreshKey(state: PagingState<String, TrashItem>): String? = null
}
