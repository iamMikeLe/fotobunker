import { eq } from "drizzle-orm";
import type { BetterSQLite3Database } from "drizzle-orm/better-sqlite3";
import { settings } from "../database/schema.sqlite.js";
import type { SettingsStore } from "./store.js";

// Keep in step with store.postgres.ts.
export function createSqliteSettingsStore(db: BetterSQLite3Database): SettingsStore {
  return {
    get: (key) =>
      Promise.resolve(db.select().from(settings).where(eq(settings.key, key)).get()?.value),
    set: (key, value, now) => {
      db.insert(settings)
        .values({ key, value, updatedAt: now })
        .onConflictDoUpdate({ target: settings.key, set: { value, updatedAt: now } })
        .run();
      return Promise.resolve();
    },
    setIfMissing: (key, value, now) => {
      db.insert(settings).values({ key, value, updatedAt: now }).onConflictDoNothing().run();
      const stored = db.select().from(settings).where(eq(settings.key, key)).get();
      return Promise.resolve(stored?.value ?? value);
    },
  };
}
