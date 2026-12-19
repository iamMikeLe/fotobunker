import { and, eq, inArray, isNotNull, lte, notExists, sql } from "drizzle-orm";
import type { NodePgDatabase } from "drizzle-orm/node-postgres";
import { albums, jobs, media, sessions, users } from "../database/schema.postgres.js";
import type { PurgeStore } from "./purge-store.js";

// Keep in step with purge-store.sqlite.ts.
export function createPostgresPurgeStore(db: NodePgDatabase): PurgeStore {
  /** The user, if they are removed and their deletion has started. */
  const claimed = (id: string) =>
    db
      .select({ id: users.id })
      .from(users)
      .where(and(eq(users.id, id), isNotNull(users.removedAt), isNotNull(users.purgeStartedAt)));

  return {
    listDue: async (cutoff) => {
      const rows = await db
        .select({ id: users.id })
        .from(users)
        .where(and(isNotNull(users.removedAt), lte(users.removedAt, cutoff)));
      return rows.map((row) => row.id);
    },
    claim: async (id, cutoff, now) => {
      const claimedRows = await db
        .update(users)
        .set({ purgeStartedAt: sql`coalesce(${users.purgeStartedAt}, ${now})` })
        .where(and(eq(users.id, id), isNotNull(users.removedAt), lte(users.removedAt, cutoff)))
        .returning({ id: users.id });
      return claimedRows.length > 0;
    },
    deleteSessions: async (id) => {
      await db
        .delete(sessions)
        .where(and(eq(sessions.userId, id), inArray(sessions.userId, claimed(id))));
    },
    listMedia: (id, limit) =>
      db
        .select({ id: media.id, path: media.path })
        .from(media)
        .where(and(eq(media.userId, id), inArray(media.userId, claimed(id))))
        .limit(limit),
    deleteMedia: async (id, mediaIds) => {
      const owned = and(
        eq(media.userId, id),
        inArray(media.id, mediaIds),
        inArray(media.userId, claimed(id)),
      );
      await db.transaction(async (tx) => {
        await tx
          .delete(jobs)
          .where(
            inArray(
              sql`${jobs.payload}->>'mediaId'`,
              tx.select({ id: media.id }).from(media).where(owned),
            ),
          );
        await tx.delete(media).where(owned);
      });
    },
    deleteAlbums: async (id) => {
      await db
        .delete(albums)
        .where(and(eq(albums.userId, id), inArray(albums.userId, claimed(id))));
    },
    deleteUser: async (id) => {
      const deleted = await db
        .delete(users)
        .where(
          and(
            eq(users.id, id),
            isNotNull(users.removedAt),
            isNotNull(users.purgeStartedAt),
            notExists(db.select({ id: media.id }).from(media).where(eq(media.userId, id))),
          ),
        )
        .returning({ id: users.id });
      return deleted.length > 0;
    },
  };
}
