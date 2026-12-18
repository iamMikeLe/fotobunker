import { and, eq, inArray, or, sql } from "drizzle-orm";
import type { NodePgDatabase } from "drizzle-orm/node-postgres";
import { media, users } from "../database/schema.postgres.js";
import { fitsQuota } from "../uploads/quota.js";
import { hashesOf, type InsertResult, type MediaStore } from "./store.js";

// Keep in step with store.sqlite.ts.
export function createPostgresMediaStore(db: NodePgDatabase): MediaStore {
  const usedBytes = async (tx: Pick<typeof db, "select">, userId: string) => {
    // sum() of a bigint comes back as text on Postgres, hence mapWith(Number).
    const [row] = await tx
      .select({ total: sql<number>`coalesce(sum(${media.bytes}), 0)`.mapWith(Number) })
      .from(media)
      .where(eq(media.userId, userId));
    return row?.total ?? 0;
  };

  const findByHash = async (tx: Pick<typeof db, "select">, userId: string, hashes: string[]) => {
    const [row] = await tx
      .select({ id: media.id })
      .from(media)
      .where(
        and(
          eq(media.userId, userId),
          or(inArray(media.sha256, hashes), inArray(media.originalSha256, hashes)),
        ),
      );
    return row?.id;
  };

  return {
    findIdByHash: (userId, hash) => findByHash(db, userId, [hash]),
    usedBytes: (userId) => usedBytes(db, userId),
    insertWithinQuota: (row) =>
      db.transaction(async (tx): Promise<InsertResult> => {
        // Holding the user's row makes this user's uploads take turns, so the quota check is exact.
        const [owner] = await tx
          .select({ quota: users.quotaBytes })
          .from(users)
          .where(eq(users.id, row.userId))
          .for("update");
        const quotaBytes = owner?.quota ?? null;
        const existing = await findByHash(tx, row.userId, hashesOf(row));
        if (existing !== undefined) return { status: "duplicate", mediaId: existing };
        const incomingBytes = row.bytes;
        if (!fitsQuota({ quotaBytes, usedBytes: await usedBytes(tx, row.userId), incomingBytes })) {
          return { status: "quota_exceeded" };
        }
        await tx.insert(media).values(row);
        return { status: "created" };
      }),
    remove: async (id) => {
      await db.delete(media).where(eq(media.id, id));
    },
  };
}
