import { and, eq, isNull, sql } from "drizzle-orm";
import type { NodePgDatabase } from "drizzle-orm/node-postgres";
import { media, sessions, users } from "../database/schema.postgres.js";
import type { ChangeResult, UserStore } from "./store.js";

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
        .onConflictDoNothing()
        .returning({ id: users.id });
      return inserted.length > 0;
    },
    applyUserChange: (id, change, { revokeSessions, keepAnAdmin }) =>
      db.transaction(async (tx): Promise<ChangeResult> => {
        if (keepAnAdmin) {
          // Locking the active admins makes a second change wait, then see the first one's result.
          const admins = await tx
            .select({ id: users.id })
            .from(users)
            .where(and(eq(users.role, "admin"), isNull(users.disabledAt)))
            .for("update");
          if (!admins.some((admin) => admin.id !== id)) return "last_admin";
        }
        // An empty change has nothing to set; only check that the user exists.
        const found =
          Object.keys(change).length === 0
            ? await tx.select({ id: users.id }).from(users).where(eq(users.id, id))
            : await tx
                .update(users)
                .set(change)
                .where(eq(users.id, id))
                .returning({ id: users.id });
        if (found.length === 0) return "missing";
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
