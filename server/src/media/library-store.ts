import type { Database } from "../database/connection.js";
import type { Media } from "../database/types.js";
import type { Cursor } from "./cursor.js";
import { createPostgresLibraryStore } from "./library-store.postgres.js";
import { createSqliteLibraryStore } from "./library-store.sqlite.js";

export interface ExpiredMedia {
  id: string;
  userId: string;
  path: string;
}

/** The queries behind the timeline, the trash and the storage summary, the same on SQLite and Postgres. */
export interface LibraryStore {
  /** The user's items not in the trash, newest `takenAt` first, ties broken by id; `before` is exclusive. */
  listTimeline: (
    userId: string,
    page: { before?: Cursor | undefined; limit: number },
  ) => Promise<Media[]>;
  /**
   * The user's trash, most recently deleted first. Items deleted at or before `retainedSince` are
   * past their retention time and left out. `before` is a (deletion time, id) position.
   */
  listTrash: (
    userId: string,
    page: { before?: Cursor | undefined; limit: number; retainedSince: Date },
  ) => Promise<Media[]>;
  /** The user's item, trash included; undefined for an unknown id or somebody else's. */
  find: (userId: string, id: string) => Promise<Media | undefined>;
  /** Puts the item in the trash, keeping the first deletion time. False when the user has no such item. */
  moveToTrash: (userId: string, id: string, now: Date) => Promise<boolean>;
  /**
   * Puts the user's items in the trash in one statement. Ids that are unknown, somebody else's or
   * already in the trash are skipped (the first deletion time is kept).
   */
  moveManyToTrash: (userId: string, ids: string[], now: Date) => Promise<void>;
  /**
   * Takes the item out of the trash. Undefined when the user has no such item or it was deleted at
   * or before `retainedSince`; an item that is not in the trash comes back unchanged.
   */
  restore: (userId: string, id: string, retainedSince: Date) => Promise<Media | undefined>;
  /** Items deleted at or before `retainedSince`, oldest deletion first; `offset` skips that many. */
  listExpired: (retainedSince: Date, limit: number, offset?: number) => Promise<ExpiredMedia[]>;
  /** Whether a row with this id exists, whoever owns it. */
  exists: (id: string) => Promise<boolean>;
  /** Deletes the row of an item that was trashed at or before `retainedSince`; any other item is left alone. */
  purge: (id: string, retainedSince: Date) => Promise<void>;
  /** Bytes stored (trash included) and bytes saved by optimising; undefined when the user has no media. */
  usageOf: (userId: string) => Promise<{ usedBytes: number; savedBytes: number } | undefined>;
}

export function createLibraryStore(database: Database): LibraryStore {
  return database.dialect === "sqlite"
    ? createSqliteLibraryStore(database.db)
    : createPostgresLibraryStore(database.db);
}
