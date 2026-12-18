import type { Database } from "../database/connection.js";
import { createPostgresSettingsStore } from "./store.postgres.js";
import { createSqliteSettingsStore } from "./store.sqlite.js";

/** Reads and writes rows of the `settings` table, the same on SQLite and Postgres. */
export interface SettingsStore {
  get: (key: string) => Promise<string | undefined>;
  /** Stores `value` under `key`, replacing what was there. */
  set: (key: string, value: string, now: Date) => Promise<void>;
  /** Stores `value` unless the key already has one; returns what is stored, whoever wrote it. */
  setIfMissing: (key: string, value: string, now: Date) => Promise<string>;
}

export function createSettingsStore(database: Database): SettingsStore {
  return database.dialect === "sqlite"
    ? createSqliteSettingsStore(database.db)
    : createPostgresSettingsStore(database.db);
}
