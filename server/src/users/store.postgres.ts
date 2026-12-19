import { and, eq, gt, isNotNull, isNull, sql } from "drizzle-orm";
import type { NodePgDatabase } from "drizzle-orm/node-postgres";
import { media, sessions, users } from "../database/schema.postgres.js";
import {
  isActiveAdmin,
  mayRemoveAdmin,
  removesActiveAdmin,
  toColumns,
  type ChangeResult,
  type RemoveResult,
  type RestoreResult,
  type UserStore,
} from "./store.js";

type Transaction = Parameters<Parameters<NodePgDatabase["transaction"]>[0]>[0];

// Admins are locked in id order before the target, so two changes cannot lock each other.
const lockActiveAdmins = (tx: Transaction) =>
  tx
    .select({ id: users.id })
    .from(users)
    .where(and(eq(users.role, "admin"), isNull(users.disabledAt), isNull(users.removedAt)))
    .orderBy(users.id)
    .for("update");

// Keep in step with store.sqlite.ts.
export function createPostgresUserStore(db: NodePgDatabase): UserStore {
  return {
    listUsers: () => db.select().from(users).orderBy(users.createdAt),
    findUserById: async (id) => {
      const [row] = await db.select().from(users).where(eq(users.id, id));
      return row;
    },
    insertUser: async (user) => {
      const inserted = await db
        .insert(users)
        .values(user)
        .onConflictDoNothing({ target: users.username })
        .returning({ id: users.id });
      return inserted.length > 0;
    },
    applyUserChange: (id, change, { revokeSessions, now }) =>
      db.transaction(async (tx): Promise<ChangeResult> => {
        if (mayRemoveAdmin(change)) await lockActiveAdmins(tx);
        const [row] = await tx.select().from(users).where(eq(users.id, id)).for("update");
        if (row === undefined) return "missing";
        if (row.removedAt !== null) return "removed";
        if (removesActiveAdmin(row, change)) {
          // The target may have become an admin while we waited, so look again.
          const admins = await lockActiveAdmins(tx);
          if (!admins.some((admin) => admin.id !== id)) return "last_admin";
        }
        const columns = toColumns(row, change, now);
        if (columns !== undefined) await tx.update(users).set(columns).where(eq(users.id, id));
        if (revokeSessions) await tx.delete(sessions).where(eq(sessions.userId, id));
        return "applied";
      }),
    removeUser: (id, actingUserId, now) =>
      db.transaction(async (tx): Promise<RemoveResult> => {
        if (id === actingUserId) return "self";
        await lockActiveAdmins(tx);
        const [row] = await tx.select().from(users).where(eq(users.id, id)).for("update");
        if (row === undefined) return "missing";
        if (row.removedAt !== null) return "already_removed";
        if (isActiveAdmin(row)) {
          const admins = await lockActiveAdmins(tx);
          if (!admins.some((admin) => admin.id !== id)) return "last_admin";
        }
        await tx.update(users).set({ removedAt: now }).where(eq(users.id, id));
        await tx.delete(sessions).where(eq(sessions.userId, id));
        return "removed";
      }),
    restoreUser: (id, now, retainedSince) =>
      db.transaction(async (tx): Promise<RestoreResult> => {
        const [row] = await tx.select().from(users).where(eq(users.id, id)).for("update");
        if (row === undefined) return "missing";
        if (row.removedAt === null) return "not_removed";
        // The same guard as the final deletion's claim: one of the two wins.
        const restored = await tx
          .update(users)
          .set({ removedAt: null })
          .where(
            and(eq(users.id, id), gt(users.removedAt, retainedSince), isNull(users.purgeStartedAt)),
          )
          .returning({ id: users.id });
        if (restored.length === 0) return "expired";
        // A sign-in that passed its check just before the removal may have left a session.
        await tx.delete(sessions).where(eq(sessions.userId, id));
        // A clock set back since the removal must not move the trash into the past.
        const shift = Math.max(0, now.getTime() - row.removedAt.getTime());
        // Only what was still in the trash when the user was removed; the rest was already past its time.
        const trashedSince = new Date(
          row.removedAt.getTime() - (now.getTime() - retainedSince.getTime()),
        );
        await tx
          .update(media)
          .set({ deletedAt: sql`${media.deletedAt} + ${shift} * interval '1 millisecond'` })
          .where(
            and(
              eq(media.userId, id),
              isNotNull(media.deletedAt),
              gt(media.deletedAt, trashedSince),
            ),
          );
        return "restored";
      }),
    // sum() of a bigint comes back as text on Postgres, hence mapWith(Number).
    usageByUser: () =>
      db
        .select({
          userId: media.userId,
          usedBytes: sql<number>`sum(${media.bytes})`.mapWith(Number),
          savedBytes:
            sql<number>`sum(case when ${media.originalBytes} > ${media.bytes} then ${media.originalBytes} - ${media.bytes} else 0 end)`.mapWith(
              Number,
            ),
        })
        .from(media)
        .groupBy(media.userId),
  };
}
