import { and, eq, isNull, sql } from "drizzle-orm";
import type { NodePgDatabase } from "drizzle-orm/node-postgres";
import { media, sessions, users } from "../database/schema.postgres.js";
import {
  mayRemoveAdmin,
  removesActiveAdmin,
  toColumns,
  type ChangeResult,
  type UserStore,
} from "./store.js";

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
        // Admins are locked in id order before the target, so two changes cannot lock each other.
        const lockActiveAdmins = () =>
          tx
            .select({ id: users.id })
            .from(users)
            .where(and(eq(users.role, "admin"), isNull(users.disabledAt)))
            .orderBy(users.id)
            .for("update");
        if (mayRemoveAdmin(change)) await lockActiveAdmins();
        const [row] = await tx.select().from(users).where(eq(users.id, id)).for("update");
        if (row === undefined) return "missing";
        if (removesActiveAdmin(row, change)) {
          // The target may have become an admin while we waited, so look again.
          const admins = await lockActiveAdmins();
          if (!admins.some((admin) => admin.id !== id)) return "last_admin";
        }
        const columns = toColumns(row, change, now);
        if (columns !== undefined) await tx.update(users).set(columns).where(eq(users.id, id));
        if (revokeSessions) await tx.delete(sessions).where(eq(sessions.userId, id));
        return "applied";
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
