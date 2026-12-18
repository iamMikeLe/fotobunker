import { and, eq, gt, inArray, sql } from "drizzle-orm";
import type { NodePgDatabase } from "drizzle-orm/node-postgres";
import { media, users } from "../database/schema.postgres.js";
import { fitsQuota } from "../uploads/quota.js";
import { bestMatch, hashesOf, type InsertResult, type Match, type MediaStore } from "./store.js";
import { retainedSince } from "./trash.js";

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

  // The exact lookup on the unique (user, sha256) index, then the one on (user, original_sha256).
  const matchOn = async (
    tx: Pick<typeof db, "select">,
    userId: string,
    column: typeof media.sha256 | typeof media.originalSha256,
    hashes: string[],
  ): Promise<Match | undefined> => {
    const [row] = await tx
      .select({ id: media.id, path: media.path, deletedAt: media.deletedAt })
      .from(media)
      .where(and(eq(media.userId, userId), inArray(column, hashes)))
      .orderBy(sql`${media.deletedAt} is not null`);
    return row;
  };

  const findMatch = async (tx: Pick<typeof db, "select">, userId: string, hashes: string[]) =>
    bestMatch(
      await matchOn(tx, userId, media.sha256, hashes),
      await matchOn(tx, userId, media.originalSha256, hashes),
    );

  return {
    findIdByHash: async (userId, hash) => {
      const match = await findMatch(db, userId, [hash]);
      return match?.deletedAt === null ? match.id : undefined;
    },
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
        const existing = await findMatch(tx, row.userId, hashesOf(row));
        if (existing?.deletedAt === null) return { status: "duplicate", mediaId: existing.id };
        if (existing) {
          // Same window as the restore route, so the hourly sweep (which takes older items) cannot race it.
          const restored = await tx
            .update(media)
            .set({ deletedAt: null })
            .where(and(eq(media.id, existing.id), gt(media.deletedAt, retainedSince(new Date()))))
            .returning({ id: media.id });
          return restored.length > 0
            ? { status: "duplicate", mediaId: existing.id }
            : { status: "trash_expired", item: { id: existing.id, path: existing.path } };
        }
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
