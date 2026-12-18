import { eq } from "drizzle-orm";
import type { NodePgDatabase } from "drizzle-orm/node-postgres";
import { settings } from "../database/schema.postgres.js";
import type { SettingsStore } from "./store.js";

// Keep in step with store.sqlite.ts.
export function createPostgresSettingsStore(db: NodePgDatabase): SettingsStore {
  return {
    get: async (key) => {
      const [row] = await db.select().from(settings).where(eq(settings.key, key));
      return row?.value;
    },
    set: async (key, value, now) => {
      await db
        .insert(settings)
        .values({ key, value, updatedAt: now })
        .onConflictDoUpdate({ target: settings.key, set: { value, updatedAt: now } });
    },
    setIfMissing: async (key, value, now) => {
      await db.insert(settings).values({ key, value, updatedAt: now }).onConflictDoNothing();
      const [stored] = await db.select().from(settings).where(eq(settings.key, key));
      return stored?.value ?? value;
    },
  };
}
