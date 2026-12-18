import { and, eq, sql } from "drizzle-orm";
import type { BetterSQLite3Database } from "drizzle-orm/better-sqlite3";
import { media, users } from "../database/schema.sqlite.js";
import { fitsQuota } from "../uploads/quota.js";
import type { InsertResult, MediaStore } from "./store.js";

// Keep in step with store.postgres.ts.
export function createSqliteMediaStore(db: BetterSQLite3Database): MediaStore {
  const usedBytes = (tx: Pick<typeof db, "select">, userId: string) =>
    tx
      .select({ total: sql<number>`coalesce(sum(${media.bytes}), 0)`.mapWith(Number) })
      .from(media)
      .where(eq(media.userId, userId))
      .get()?.total ?? 0;

  return {
    findIdBySha256: (userId, sha256) =>
      Promise.resolve(
        db
          .select({ id: media.id })
          .from(media)
          .where(and(eq(media.userId, userId), eq(media.sha256, sha256)))
          .get()?.id,
      ),
    usedBytes: (userId) => Promise.resolve(usedBytes(db, userId)),
    // better-sqlite3 is synchronous, so nothing else runs between the checks and the insert.
    insertWithinQuota: (row) =>
      Promise.resolve(
        db.transaction((tx): InsertResult => {
          const existing = tx
            .select({ id: media.id })
            .from(media)
            .where(and(eq(media.userId, row.userId), eq(media.sha256, row.sha256)))
            .get();
          if (existing) return { status: "duplicate", mediaId: existing.id };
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
