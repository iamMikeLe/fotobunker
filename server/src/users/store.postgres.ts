import { and, count, eq, isNull, sql } from "drizzle-orm";
import type { NodePgDatabase } from "drizzle-orm/node-postgres";
import { media, sessions, users } from "../database/schema.postgres.js";
import type { UserStore } from "./store.js";

// Keep in step with store.sqlite.ts.
export function createPostgresUserStore(db: NodePgDatabase): UserStore {
  return {
    listUsers: () => db.select().from(users).orderBy(users.createdAt),
    findUserById: async (id) => {
      const [row] = await db.select().from(users).where(eq(users.id, id));
      return row;
    },
    findUserByUsername: async (username) => {
      const [row] = await db.select().from(users).where(eq(users.username, username));
      return row;
    },
    insertUser: async (user) => {
      await db.insert(users).values(user);
    },
    updateUser: async (id, change) => {
      await db.update(users).set(change).where(eq(users.id, id));
    },
    countActiveAdmins: async () => {
      const [row] = await db
        .select({ total: count() })
        .from(users)
        .where(and(eq(users.role, "admin"), isNull(users.disabledAt)));
      return row?.total ?? 0;
    },
    deleteSessionsOfUser: async (userId) => {
      await db.delete(sessions).where(eq(sessions.userId, userId));
    },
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
