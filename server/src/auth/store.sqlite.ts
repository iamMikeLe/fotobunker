import { and, count, eq } from "drizzle-orm";
import type { BetterSQLite3Database } from "drizzle-orm/better-sqlite3";
import { sessions, settings, users } from "../database/schema.sqlite.js";
import type { AuthStore } from "./store.js";

// Keep in step with store.postgres.ts.
export function createSqliteStore(db: BetterSQLite3Database): AuthStore {
  return {
    countUsers: () => Promise.resolve(db.select({ total: count() }).from(users).get()?.total ?? 0),
    findUserByUsername: (username) =>
      Promise.resolve(db.select().from(users).where(eq(users.username, username)).get()),
    findUserById: (id) => Promise.resolve(db.select().from(users).where(eq(users.id, id)).get()),
    insertUser: (user) => {
      db.insert(users).values(user).run();
      return Promise.resolve();
    },
    insertSession: (session) => {
      db.insert(sessions).values(session).run();
      return Promise.resolve();
    },
    findSession: (id) =>
      Promise.resolve(db.select().from(sessions).where(eq(sessions.id, id)).get()),
    rotateSession: (id, expectedHash, change) => {
      const updated = db
        .update(sessions)
        .set(change)
        .where(and(eq(sessions.id, id), eq(sessions.refreshTokenHash, expectedHash)))
        .returning({ id: sessions.id })
        .all();
      return Promise.resolve(updated.length > 0);
    },
    deleteSession: (id, userId) => {
      db.delete(sessions)
        .where(
          userId === undefined
            ? eq(sessions.id, id)
            : and(eq(sessions.id, id), eq(sessions.userId, userId)),
        )
        .run();
      return Promise.resolve();
    },
    ensureSetting: (key, value, now) => {
      db.insert(settings).values({ key, value, updatedAt: now }).onConflictDoNothing().run();
      const stored = db.select().from(settings).where(eq(settings.key, key)).get();
      return Promise.resolve(stored?.value ?? value);
    },
  };
}
