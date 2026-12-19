import { and, count, eq, gt, isNotNull, isNull, ne, sql } from "drizzle-orm";
import type { BetterSQLite3Database } from "drizzle-orm/better-sqlite3";
import { media, sessions, users } from "../database/schema.sqlite.js";
import {
  isActiveAdmin,
  removesActiveAdmin,
  toColumns,
  type ChangeResult,
  type RemoveResult,
  type RestoreResult,
  type UserStore,
} from "./store.js";

const activeAdminsExcept = (id: string) =>
  and(eq(users.role, "admin"), isNull(users.disabledAt), isNull(users.removedAt), ne(users.id, id));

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
          if (row.removedAt !== null) return "removed";
          if (removesActiveAdmin(row, change)) {
            const others = tx
              .select({ total: count() })
              .from(users)
              .where(activeAdminsExcept(id))
              .get();
            if ((others?.total ?? 0) === 0) return "last_admin";
          }
          const columns = toColumns(row, change, now);
          if (columns !== undefined) tx.update(users).set(columns).where(eq(users.id, id)).run();
          if (revokeSessions) tx.delete(sessions).where(eq(sessions.userId, id)).run();
          return "applied";
        }),
      ),
    removeUser: (id, actingUserId, now) =>
      Promise.resolve(
        db.transaction((tx): RemoveResult => {
          if (id === actingUserId) return "self";
          const row = tx.select().from(users).where(eq(users.id, id)).get();
          if (row === undefined) return "missing";
          if (row.removedAt !== null) return "already_removed";
          if (isActiveAdmin(row)) {
            const others = tx
              .select({ total: count() })
              .from(users)
              .where(activeAdminsExcept(id))
              .get();
            if ((others?.total ?? 0) === 0) return "last_admin";
          }
          tx.update(users).set({ removedAt: now }).where(eq(users.id, id)).run();
          tx.delete(sessions).where(eq(sessions.userId, id)).run();
          return "removed";
        }),
      ),
    restoreUser: (id, now, retainedSince) =>
      Promise.resolve(
        db.transaction((tx): RestoreResult => {
          const row = tx.select().from(users).where(eq(users.id, id)).get();
          if (row === undefined) return "missing";
          if (row.removedAt === null) return "not_removed";
          // The same guard as the final deletion's claim: one of the two wins.
          const restored = tx
            .update(users)
            .set({ removedAt: null })
            .where(
              and(
                eq(users.id, id),
                gt(users.removedAt, retainedSince),
                isNull(users.purgeStartedAt),
              ),
            )
            .returning({ id: users.id })
            .all();
          if (restored.length === 0) return "expired";
          // A sign-in that passed its check just before the removal may have left a session.
          tx.delete(sessions).where(eq(sessions.userId, id)).run();
          // A clock set back since the removal must not move the trash into the past.
          const shift = Math.max(0, now.getTime() - row.removedAt.getTime());
          // Only what was still in the trash when the user was removed; the rest was already past its time.
          const trashedSince = new Date(
            row.removedAt.getTime() - (now.getTime() - retainedSince.getTime()),
          );
          tx.update(media)
            .set({ deletedAt: sql`${media.deletedAt} + ${shift}` })
            .where(
              and(
                eq(media.userId, id),
                isNotNull(media.deletedAt),
                gt(media.deletedAt, trashedSince),
              ),
            )
            .run();
          return "restored";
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
