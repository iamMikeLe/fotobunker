import { and, eq, gt, inArray, sql } from "drizzle-orm";
import type { BetterSQLite3Database } from "drizzle-orm/better-sqlite3";
import { media, users } from "../database/schema.sqlite.js";
import { fitsQuota } from "../uploads/quota.js";
import { bestMatch, hashesOf, type InsertResult, type Match, type MediaStore } from "./store.js";
import { retainedSince } from "./trash.js";

// Keep in step with store.postgres.ts.
export function createSqliteMediaStore(db: BetterSQLite3Database): MediaStore {
  const usedBytes = (tx: Pick<typeof db, "select">, userId: string) =>
    tx
      .select({ total: sql<number>`coalesce(sum(${media.bytes}), 0)`.mapWith(Number) })
      .from(media)
      .where(eq(media.userId, userId))
      .get()?.total ?? 0;

  // The exact lookup on the unique (user, sha256) index, then the one on (user, original_sha256).
  const matchOn = (
    tx: Pick<typeof db, "select">,
    userId: string,
    column: typeof media.sha256 | typeof media.originalSha256,
    hashes: string[],
  ): Match | undefined =>
    tx
      .select({ id: media.id, path: media.path, deletedAt: media.deletedAt })
      .from(media)
      .where(and(eq(media.userId, userId), inArray(column, hashes)))
      .orderBy(sql`${media.deletedAt} is not null`)
      .get();

  const findMatch = (tx: Pick<typeof db, "select">, userId: string, hashes: string[]) =>
    bestMatch(
      matchOn(tx, userId, media.sha256, hashes),
      matchOn(tx, userId, media.originalSha256, hashes),
    );

  return {
    findIdByHash: (userId, hash) => {
      const match = findMatch(db, userId, [hash]);
      return Promise.resolve(match?.deletedAt === null ? match.id : undefined);
    },
    usedBytes: (userId) => Promise.resolve(usedBytes(db, userId)),
    // better-sqlite3 is synchronous, so nothing else runs between the checks and the insert.
    insertWithinQuota: (row) =>
      Promise.resolve(
        db.transaction((tx): InsertResult => {
          const existing = findMatch(tx, row.userId, hashesOf(row));
          if (existing?.deletedAt === null) return { status: "duplicate", mediaId: existing.id };
          if (existing) {
            // Same window as the restore route, so the hourly sweep (which takes older items) cannot race it.
            const restored = tx
              .update(media)
              .set({ deletedAt: null })
              .where(and(eq(media.id, existing.id), gt(media.deletedAt, retainedSince(new Date()))))
              .returning({ id: media.id })
              .all();
            return restored.length > 0
              ? { status: "duplicate", mediaId: existing.id }
              : { status: "trash_expired", item: { id: existing.id, path: existing.path } };
          }
          const quotaBytes =
            tx.select({ quota: users.quotaBytes }).from(users).where(eq(users.id, row.userId)).get()
              ?.quota ?? null;
          const incomingBytes = row.bytes;
          if (!fitsQuota({ quotaBytes, usedBytes: usedBytes(tx, row.userId), incomingBytes })) {
            return { status: "quota_exceeded" };
          }
          tx.insert(media).values(row).run();
          return { status: "created" };
        }),
      ),
    remove: (id) => {
      db.delete(media).where(eq(media.id, id)).run();
      return Promise.resolve();
    },
  };
}
