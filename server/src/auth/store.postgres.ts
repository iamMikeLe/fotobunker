import { and, count, eq } from "drizzle-orm";
import type { NodePgDatabase } from "drizzle-orm/node-postgres";
import { sessions, settings, users } from "../database/schema.postgres.js";
import type { AuthStore } from "./store.js";

// Keep in step with store.sqlite.ts.
export function createPostgresStore(db: NodePgDatabase): AuthStore {
  return {
    countUsers: async () => {
      const [row] = await db.select({ total: count() }).from(users);
      return row?.total ?? 0;
    },
    findUserByUsername: async (username) => {
      const [row] = await db.select().from(users).where(eq(users.username, username));
      return row;
    },
    findUserById: async (id) => {
      const [row] = await db.select().from(users).where(eq(users.id, id));
      return row;
    },
    insertUser: async (user) => {
      await db.insert(users).values(user);
    },
    insertSession: async (session) => {
      await db.insert(sessions).values(session);
    },
    findSession: async (id) => {
      const [row] = await db.select().from(sessions).where(eq(sessions.id, id));
      return row;
    },
    rotateSession: async (id, expectedHash, change) => {
      const updated = await db
        .update(sessions)
        .set(change)
        .where(and(eq(sessions.id, id), eq(sessions.refreshTokenHash, expectedHash)))
        .returning({ id: sessions.id });
      return updated.length > 0;
    },
    deleteSession: async (id, userId) => {
      await db
        .delete(sessions)
        .where(
          userId === undefined
            ? eq(sessions.id, id)
            : and(eq(sessions.id, id), eq(sessions.userId, userId)),
        );
    },
    ensureSetting: async (key, value, now) => {
      await db.insert(settings).values({ key, value, updatedAt: now }).onConflictDoNothing();
      const [stored] = await db.select().from(settings).where(eq(settings.key, key));
      return stored?.value ?? value;
    },
  };
}
