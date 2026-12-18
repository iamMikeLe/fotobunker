import { and, count, eq, isNull, ne, sql } from "drizzle-orm";
import type { BetterSQLite3Database } from "drizzle-orm/better-sqlite3";
import { media, sessions, users } from "../database/schema.sqlite.js";
import { removesActiveAdmin, toColumns, type ChangeResult, type UserStore } from "./store.js";

// Keep in step with store.postgres.ts.
export function createSqliteUserStore(db: BetterSQLite3Database): UserStore {
  return {
    listUsers: () => Promise.resolve(db.select().from(users).orderBy(users.createdAt).all()),
    findUserById: (id) => Promise.resolve(db.select().from(users).where(eq(users.id, id)).get()),
    insertUser: (user) =>
      Promise.resolve(
        db
          .insert(users)
          .values(user)
          .onConflictDoNothing({ target: users.username })
          .returning({ id: users.id })
          .all().length > 0,
      ),
    // better-sqlite3 is synchronous, so nothing else runs between the check and the update.
    applyUserChange: (id, change, { revokeSessions, now }) =>
      Promise.resolve(
        db.transaction((tx): ChangeResult => {
          const row = tx.select().from(users).where(eq(users.id, id)).get();
          if (row === undefined) return "missing";
          if (removesActiveAdmin(row, change)) {
            const others = tx
              .select({ total: count() })
              .from(users)
              .where(and(eq(users.role, "admin"), isNull(users.disabledAt), ne(users.id, id)))
              .get();
            if ((others?.total ?? 0) === 0) return "last_admin";
          }
          const columns = toColumns(row, change, now);
          if (columns !== undefined) tx.update(users).set(columns).where(eq(users.id, id)).run();
          if (revokeSessions) tx.delete(sessions).where(eq(sessions.userId, id)).run();
          return "applied";
        }),
      ),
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
