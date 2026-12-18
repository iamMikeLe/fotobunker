import { and, eq, inArray, or, sql } from "drizzle-orm";
import type { BetterSQLite3Database } from "drizzle-orm/better-sqlite3";
import { media, users } from "../database/schema.sqlite.js";
import { fitsQuota } from "../uploads/quota.js";
import { hashesOf, type InsertResult, type MediaStore } from "./store.js";

// Keep in step with store.postgres.ts.
export function createSqliteMediaStore(db: BetterSQLite3Database): MediaStore {
  const usedBytes = (tx: Pick<typeof db, "select">, userId: string) =>
    tx
      .select({ total: sql<number>`coalesce(sum(${media.bytes}), 0)`.mapWith(Number) })
      .from(media)
      .where(eq(media.userId, userId))
      .get()?.total ?? 0;

  const findByHash = (tx: Pick<typeof db, "select">, userId: string, hashes: string[]) =>
    tx
      .select({ id: media.id })
      .from(media)
      .where(
        and(
          eq(media.userId, userId),
          or(inArray(media.sha256, hashes), inArray(media.originalSha256, hashes)),
        ),
      )
      .get()?.id;

  return {
    findIdByHash: (userId, hash) => Promise.resolve(findByHash(db, userId, [hash])),
    usedBytes: (userId) => Promise.resolve(usedBytes(db, userId)),
    // better-sqlite3 is synchronous, so nothing else runs between the checks and the insert.
    insertWithinQuota: (row) =>
      Promise.resolve(
        db.transaction((tx): InsertResult => {
          const existing = findByHash(tx, row.userId, hashesOf(row));
          if (existing) return { status: "duplicate", mediaId: existing };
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
