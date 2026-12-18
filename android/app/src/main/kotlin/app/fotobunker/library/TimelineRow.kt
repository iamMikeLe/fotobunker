package app.fotobunker.library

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
