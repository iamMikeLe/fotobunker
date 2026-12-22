import { and, asc, desc, eq, gt, inArray, isNull, lt, lte, or, sql } from "drizzle-orm";
import type { NodePgDatabase } from "drizzle-orm/node-postgres";
import { media, users } from "../database/schema.postgres.js";
import type { LibraryStore } from "./library-store.js";

// Keep in step with library-store.sqlite.ts.
export function createPostgresLibraryStore(db: NodePgDatabase): LibraryStore {
  const owned = (userId: string, id: string) => and(eq(media.userId, userId), eq(media.id, id));

  return {
    listTimeline: (userId, { before, limit }) =>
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
        .limit(limit),
    listTrash: (userId, { before, limit, retainedSince }) =>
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
        .limit(limit),
    find: async (userId, id) => {
      const [item] = await db.select().from(media).where(owned(userId, id));
      return item;
    },
    moveToTrash: async (userId, id, now) => {
      await db
        .update(media)
        .set({ deletedAt: now })
        .where(and(owned(userId, id), isNull(media.deletedAt)));
      const [item] = await db.select({ id: media.id }).from(media).where(owned(userId, id));
      return item !== undefined;
    },
    moveManyToTrash: async (userId, ids, now) => {
      await db
        .update(media)
        .set({ deletedAt: now })
        .where(and(eq(media.userId, userId), inArray(media.id, ids), isNull(media.deletedAt)));
    },
    restore: async (userId, id, retainedSince) => {
      await db
        .update(media)
        .set({ deletedAt: null })
        .where(and(owned(userId, id), gt(media.deletedAt, retainedSince)));
      const [item] = await db.select().from(media).where(owned(userId, id));
      return item?.deletedAt === null ? item : undefined;
    },
    exists: async (id) => {
      const [row] = await db.select({ id: media.id }).from(media).where(eq(media.id, id));
      return row !== undefined;
    },
    listExpired: (retainedSince, limit, offset = 0) =>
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
        .offset(offset),
    purge: async (id, retainedSince) => {
      await db.delete(media).where(and(eq(media.id, id), lte(media.deletedAt, retainedSince)));
    },
    // sum() of a bigint comes back as text on Postgres, hence mapWith(Number).
    usageOf: async (userId) => {
      const [row] = await db
        .select({
          usedBytes: sql<number>`coalesce(sum(${media.bytes}), 0)`.mapWith(Number),
          savedBytes:
            sql<number>`coalesce(sum(case when ${media.originalBytes} > ${media.bytes} then ${media.originalBytes} - ${media.bytes} else 0 end), 0)`.mapWith(
              Number,
            ),
          items: sql<number>`count(*)`.mapWith(Number),
        })
        .from(media)
        .where(eq(media.userId, userId));
      return row === undefined || row.items === 0
        ? undefined
        : { usedBytes: row.usedBytes, savedBytes: row.savedBytes };
    },
  };
}
