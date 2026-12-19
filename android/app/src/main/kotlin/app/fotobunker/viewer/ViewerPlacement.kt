package app.fotobunker.viewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import app.fotobunker.library.TimelineItem

/** Where the viewer should open in the list it pages through. */
sealed interface Placement {
    data class Found(
        val index: Int,
    ) : Placement

    /** The item is not loaded yet; the list needs another page. */
    data object NeedMore : Placement

    /** More has to load, but the last load failed; the screen shows the error with a retry. */
    data object Failed : Placement

    /** Nothing is left to show. */
    data object Close : Placement
}

/**
 * Finds the item to show. [id] is the item that was on screen and [index] its position there (null when opening for the first time).
 * An item that is gone (deleted, then the screen was rebuilt) is replaced by its neighbour, the item now at the same position, or the
 * last one when the list has become shorter. The search never goes past [index]: it does not page through the whole library.
 */
fun resolvePlacement(
    id: String,
    index: Int?,
    ids: List<String?>,
    endReached: Boolean,
    failed: Boolean,
): Placement {
    val found = ids.indexOf(id)
    return when {
        found >= 0 -> Placement.Found(found)
        index != null && index < ids.size -> Placement.Found(maxOf(index, 0))
        endReached ->
            if (ids.isEmpty()) {
                Placement.Close
            } else if (index != null) {
                Placement.Found(ids.size - 1)
            } else {
                Placement.Close
            }
        failed -> Placement.Failed
        else -> Placement.NeedMore
    }
}

/** True when the list could not load: the first page or one further on. */
fun loadFailed(
    refresh: LoadState,
    append: LoadState,
): Boolean = refresh is LoadState.Error || append is LoadState.Error

/** The ids of a paged list without copying it; items not loaded yet read as null. */
private class IdList(
    private val items: List<TimelineItem?>,
) : AbstractList<String?>() {
    override val size get() = items.size

    override fun get(index: Int) = items[index]?.id
}

/**
 * The position to open at, once known. While it is not, this asks the list for more pages (up to the saved position) and closes
 * when nothing is left. A failed page load gives [Placement.Failed], and the search goes on after a retry.
 */
@Composable
internal fun rememberPlacement(
    id: String,
    index: Int?,
    items: LazyPagingItems<TimelineItem>,
    onClose: () -> Unit,
): Placement {
    var found by remember { mutableStateOf<Int?>(null) }
    val failed = loadFailed(items.loadState.refresh, items.loadState.append)
    val placement =
        found?.let { Placement.Found(it) }
            ?: resolvePlacement(id, index, IdList(items.itemSnapshotList), items.loadState.append.endOfPaginationReached, failed)
    if (found == null && placement is Placement.Found) found = placement.index
    LaunchedEffect(items.itemCount, placement, failed) {
        when (placement) {
            // Reading the last item makes the list load the next page.
            Placement.NeedMore -> if (items.itemCount > 0) items[items.itemCount - 1]
            Placement.Close -> onClose()
            else -> Unit
        }
    }
    return placement
}
