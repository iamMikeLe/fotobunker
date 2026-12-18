import type { Database } from "../database/connection.js";
import type { NewMedia } from "../database/types.js";
import { createPostgresMediaStore } from "./store.postgres.js";
import { createSqliteMediaStore } from "./store.sqlite.js";

export type InsertResult =
  | { status: "created" }
  /** The user already has a file with this checksum, possibly one saved a moment ago by another request. */
  | { status: "duplicate"; mediaId: string }
  | { status: "quota_exceeded" };

/** The queries behind uploads and the duplicate check, the same on SQLite and Postgres. */
export interface MediaStore {
  /** The user's item with this checksum, trash included. */
  findIdBySha256: (userId: string, sha256: string) => Promise<string | undefined>;
  /** Bytes of all the user's media, trash included. */
  usedBytes: (userId: string) => Promise<number>;
  /**
   * Saves the row unless the user has the checksum already or it would go over the user's quota.
   * The quota is read from the user's row and the media row written in one transaction that holds
   * that row, so uploads finishing together cannot all pass the check.
   */
  insertWithinQuota: (media: NewMedia) => Promise<InsertResult>;
  remove: (id: string) => Promise<void>;
}

export function createMediaStore(database: Database): MediaStore {
  return database.dialect === "sqlite"
    ? createSqliteMediaStore(database.db)
    : createPostgresMediaStore(database.db);
}
