import type { Media } from "../database/types.js";
import { encodeCursor } from "./cursor.js";
import { toMediaItem } from "./item.js";

/** `rows` holds one more than `limit` when there is a next page; the cursor points at the last item shown. */
export function toPage(rows: Media[], limit: number, timeOf: (row: Media) => Date) {
  const items = rows.slice(0, limit);
  const last = items.at(-1);
  return {
    items: items.map(toMediaItem),
    nextCursor:
      rows.length > limit && last !== undefined
        ? encodeCursor({ time: timeOf(last), id: last.id })
        : null,
  };
}
