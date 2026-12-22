import { and, asc, desc, eq, gt, inArray, isNull, lt, lte, or, sql } from "drizzle-orm";
import type { BetterSQLite3Database } from "drizzle-orm/better-sqlite3";
import { media, users } from "../database/schema.sqlite.js";
import type { LibraryStore } from "./library-store.js";

// Keep in step with library-store.postgres.ts.
export function createSqliteLibraryStore(db: BetterSQLite3Database): LibraryStore {
  const owned = (userId: string, id: string) => and(eq(media.userId, userId), eq(media.id, id));
  const find = (userId: string, id: string) =>
    db.select().from(media).where(owned(userId, id)).get();

  return {
    listTimeline: (userId, { before, limit }) =>
      Promise.resolve(
        db
          .select()
          .from(media)
          .where(
            and(
              eq(media.userId, userId),
              isNull(media.deletedAt),
              before &&
                or(
                  lt(media.takenAt, before.time),
                  and(eq(media.takenAt, before.time), lt(media.id, before.id)),
                ),
            ),
          )
          .orderBy(desc(media.takenAt), desc(media.id))
          .limit(limit)
          .all(),
      ),
    listTrash: (userId, { before, limit, retainedSince }) =>
      Promise.resolve(
        db
          .select()
          .from(media)
          .where(
            and(
              eq(media.userId, userId),
              gt(media.deletedAt, retainedSince),
              before &&
                or(
                  lt(media.deletedAt, before.time),
                  and(eq(media.deletedAt, before.time), lt(media.id, before.id)),
                ),
            ),
          )
          .orderBy(desc(media.deletedAt), desc(media.id))
          .limit(limit)
          .all(),
      ),
    find: (userId, id) => Promise.resolve(find(userId, id)),
    moveToTrash: (userId, id, now) =>
      Promise.resolve(
        db.transaction((tx) => {
          tx.update(media)
            .set({ deletedAt: now })
            .where(and(owned(userId, id), isNull(media.deletedAt)))
            .run();
          return (
            tx.select({ id: media.id }).from(media).where(owned(userId, id)).get() !== undefined
          );
        }),
      ),
    moveManyToTrash: (userId, ids, now) => {
      db.update(media)
        .set({ deletedAt: now })
        .where(and(eq(media.userId, userId), inArray(media.id, ids), isNull(media.deletedAt)))
        .run();
      return Promise.resolve();
    },
    restore: (userId, id, retainedSince) =>
      Promise.resolve(
        db.transaction((tx) => {
          tx.update(media)
            .set({ deletedAt: null })
            .where(and(owned(userId, id), gt(media.deletedAt, retainedSince)))
            .run();
          const item = tx.select().from(media).where(owned(userId, id)).get();
          return item?.deletedAt === null ? item : undefined;
        }),
      ),
    exists: (id) =>
      Promise.resolve(
        db.select({ id: media.id }).from(media).where(eq(media.id, id)).get() !== undefined,
      ),
    listExpired: (retainedSince, limit, offset = 0) =>
      Promise.resolve(
        db
          .select({ id: media.id, userId: media.userId, path: media.path })
          .from(media)
          .where(
            and(
              lte(media.deletedAt, retainedSince),
              // A user in the bin keeps their trash as it was until they are restored or deleted.
              inArray(
                media.userId,
                db.select({ id: users.id }).from(users).where(isNull(users.removedAt)),
              ),
            ),
          )
          .orderBy(asc(media.deletedAt), asc(media.id))
          .limit(limit)
          .offset(offset)
          .all(),
      ),
    purge: (id, retainedSince) => {
      db.delete(media)
        .where(and(eq(media.id, id), lte(media.deletedAt, retainedSince)))
        .run();
      return Promise.resolve();
    },
    usageOf: (userId) =>
      Promise.resolve(
        db
          .select({
            usedBytes: sql<number>`coalesce(sum(${media.bytes}), 0)`.mapWith(Number),
            savedBytes:
              sql<number>`coalesce(sum(case when ${media.originalBytes} > ${media.bytes} then ${media.originalBytes} - ${media.bytes} else 0 end), 0)`.mapWith(
                Number,
              ),
            items: sql<number>`count(*)`.mapWith(Number),
          })
          .from(media)
          .where(eq(media.userId, userId))
          .get(),
      ).then((row) =>
        row === undefined || row.items === 0
          ? undefined
          : { usedBytes: row.usedBytes, savedBytes: row.savedBytes },
      ),
  };
}
