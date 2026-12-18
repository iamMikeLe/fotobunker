package app.fotobunker.library

import androidx.paging.PagingData
import androidx.paging.insertSeparators
import androidx.paging.map
import java.time.ZoneId

/** What the grid shows, in order: a month header, or one photo or video tile. */
sealed interface TimelineRow {
    val key: String

    data class Header(
        val header: MonthHeader,
    ) : TimelineRow {
        override val key = "month-${header.month}-${header.firstItemId}"
    }

    data class Tile(
        val item: TimelineItem,
    ) : TimelineRow {
        override val key = item.id
    }
}

/** Wraps each item as a tile and puts a month header wherever the month changes. */
fun PagingData<TimelineItem>.withMonthHeaders(): PagingData<TimelineRow> {
    val phoneZone = ZoneId.systemDefault()
    return map<TimelineItem, TimelineRow> { TimelineRow.Tile(it) }
        .insertSeparators { before, after ->
            val header = monthHeaderBetween((before as? TimelineRow.Tile)?.item, (after as? TimelineRow.Tile)?.item, phoneZone)
            header?.let { TimelineRow.Header(it) }
        }
}
