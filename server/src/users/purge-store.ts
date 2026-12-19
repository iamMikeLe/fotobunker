import type { Database } from "../database/connection.js";
import { createPostgresPurgeStore } from "./purge-store.postgres.js";
import { createSqlitePurgeStore } from "./purge-store.sqlite.js";

/**
 * The queries behind the final deletion of a removed user, the same on SQLite and Postgres. Every
 * query after `claim` only touches rows of the claimed user, and does nothing for a user who is not
 * removed and claimed, so a restored user or another user can never lose anything through them.
 */
export interface PurgeStore {
  /** The users removed at or before `cutoff`, whether or not their deletion has started. */
  listDue: (cutoff: Date) => Promise<{ id: string; username: string }[]>;
  /**
   * Starts (or confirms) the user's final deletion. From then on the user cannot be restored. False
   * when the user was restored, is gone, or was removed after `cutoff`.
   */
  claim: (id: string, cutoff: Date, now: Date) => Promise<boolean>;
  deleteSessions: (id: string) => Promise<void>;
  /** Some of the user's media, in no particular order; empty when none is left. */
  listMedia: (id: string, limit: number) => Promise<{ id: string; path: string }[]>;
  /** Deletes the rows of these items (and with them their album entries) and their queued jobs, in one transaction. */
  deleteMedia: (id: string, mediaIds: string[]) => Promise<void>;
  deleteAlbums: (id: string) => Promise<void>;
  /** Deletes the user, but only when no media row is left, so no file can lose its owner. */
  deleteUser: (id: string) => Promise<boolean>;
}

export function createPurgeStore(database: Database): PurgeStore {
  return database.dialect === "sqlite"
    ? createSqlitePurgeStore(database.db)
    : createPostgresPurgeStore(database.db);
}
