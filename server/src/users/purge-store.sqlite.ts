import { and, eq, inArray, isNotNull, lte, notExists, sql } from "drizzle-orm";
import type { BetterSQLite3Database } from "drizzle-orm/better-sqlite3";
import { albums, jobs, media, sessions, users } from "../database/schema.sqlite.js";
import type { PurgeStore } from "./purge-store.js";

// Keep in step with purge-store.postgres.ts.
export function createSqlitePurgeStore(db: BetterSQLite3Database): PurgeStore {
  /** The user, if they are removed and their deletion has started. */
  const claimed = (id: string) =>
    db
      .select({ id: users.id })
      .from(users)
      .where(and(eq(users.id, id), isNotNull(users.removedAt), isNotNull(users.purgeStartedAt)));

  return {
    listDue: (cutoff) =>
      Promise.resolve(
        db
          .select({ id: users.id })
          .from(users)
          .where(and(isNotNull(users.removedAt), lte(users.removedAt, cutoff)))
          .all()
          .map((row) => row.id),
      ),
    claim: (id, cutoff, now) =>
      Promise.resolve(
        db
          .update(users)
          .set({ purgeStartedAt: sql`coalesce(${users.purgeStartedAt}, ${now.getTime()})` })
          .where(and(eq(users.id, id), isNotNull(users.removedAt), lte(users.removedAt, cutoff)))
          .returning({ id: users.id })
          .all().length > 0,
      ),
    deleteSessions: (id) => {
      db.delete(sessions)
        .where(and(eq(sessions.userId, id), inArray(sessions.userId, claimed(id))))
        .run();
      return Promise.resolve();
    },
    listMedia: (id, limit) =>
      Promise.resolve(
        db
          .select({ id: media.id, path: media.path })
          .from(media)
          .where(and(eq(media.userId, id), inArray(media.userId, claimed(id))))
          .limit(limit)
          .all(),
      ),
    deleteMedia: (id, mediaIds) => {
      const owned = and(
        eq(media.userId, id),
        inArray(media.id, mediaIds),
        inArray(media.userId, claimed(id)),
      );
      db.transaction((tx) => {
        tx.delete(jobs)
          .where(
            inArray(
              sql`json_extract(${jobs.payload}, '$.mediaId')`,
              tx.select({ id: media.id }).from(media).where(owned),
            ),
          )
          .run();
        tx.delete(media).where(owned).run();
      });
      return Promise.resolve();
    },
    deleteAlbums: (id) => {
      db.delete(albums)
        .where(and(eq(albums.userId, id), inArray(albums.userId, claimed(id))))
        .run();
      return Promise.resolve();
    },
    deleteUser: (id) =>
      Promise.resolve(
        db
          .delete(users)
          .where(
            and(
              eq(users.id, id),
              isNotNull(users.removedAt),
              isNotNull(users.purgeStartedAt),
              notExists(db.select({ id: media.id }).from(media).where(eq(media.userId, id))),
            ),
          )
          .returning({ id: users.id })
          .all().length > 0,
      ),
  };
}
