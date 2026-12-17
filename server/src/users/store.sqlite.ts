import { and, count, eq, isNull, sql } from "drizzle-orm";
import type { BetterSQLite3Database } from "drizzle-orm/better-sqlite3";
import { media, sessions, users } from "../database/schema.sqlite.js";
import type { UserStore } from "./store.js";

// Keep in step with store.postgres.ts.
export function createSqliteUserStore(db: BetterSQLite3Database): UserStore {
  return {
    listUsers: () => Promise.resolve(db.select().from(users).orderBy(users.createdAt).all()),
    findUserById: (id) => Promise.resolve(db.select().from(users).where(eq(users.id, id)).get()),
    findUserByUsername: (username) =>
      Promise.resolve(db.select().from(users).where(eq(users.username, username)).get()),
    insertUser: (user) => {
      db.insert(users).values(user).run();
      return Promise.resolve();
    },
    updateUser: (id, change) => {
      db.update(users).set(change).where(eq(users.id, id)).run();
      return Promise.resolve();
    },
    countActiveAdmins: () =>
      Promise.resolve(
        db
          .select({ total: count() })
          .from(users)
          .where(and(eq(users.role, "admin"), isNull(users.disabledAt)))
          .get()?.total ?? 0,
      ),
    deleteSessionsOfUser: (userId) => {
      db.delete(sessions).where(eq(sessions.userId, userId)).run();
      return Promise.resolve();
    },
    usageByUser: () =>
      Promise.resolve(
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
          .groupBy(media.userId)
          .all(),
      ),
  };
}
