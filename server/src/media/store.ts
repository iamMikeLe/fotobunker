import type { Database } from "../database/connection.js";
import type { NewMedia } from "../database/types.js";
import { createPostgresMediaStore } from "./store.postgres.js";
import { createSqliteMediaStore } from "./store.sqlite.js";

export type InsertResult =
  | { status: "created" }
  /** The user already has this file or its original (by either checksum), possibly one saved a moment ago by another request. */
  | { status: "duplicate"; mediaId: string }
  /**
   * Internal: the only match is in the trash past its retention time, so it cannot be restored and
   * still blocks the unique checksum. Nothing was saved; the caller purges `item` (see `purgeItem`) and
   * inserts again.
   */
  | { status: "trash_expired"; item: { id: string; path: string } }
  | { status: "quota_exceeded" };

/** The queries behind uploads and the duplicate check, the same on SQLite and Postgres. */
export interface MediaStore {
  /** The user's item whose file or original file has this checksum; the trash is not searched. */
  findIdByHash: (userId: string, hash: string) => Promise<string | undefined>;
  /** Bytes of all the user's media, trash included. */
  usedBytes: (userId: string) => Promise<number>;
  /**
   * Saves the row unless the user has the file or its original already or it would go over the user's quota.
   * A match in the trash is brought back (a "duplicate" answer), unless it is past its retention time.
   * The quota is read from the user's row and the media row written in one transaction that holds
   * that row, so uploads finishing together cannot all pass the check.
   */
  insertWithinQuota: (media: NewMedia) => Promise<InsertResult>;
  remove: (id: string) => Promise<void>;
}

/** What a duplicate lookup finds: the item, and when it was trashed (null when it is in the library). */
export interface Match {
  id: string;
  path: string;
  deletedAt: Date | null;
}

/** The match to answer with: an item in the library wins over one in the trash. */
export function bestMatch(...candidates: (Match | undefined)[]): Match | undefined {
  const found = candidates.filter((match) => match !== undefined);
  return found.find((match) => match.deletedAt === null) ?? found[0];
}

/** Both checksums a new row answers to: its own file and the original it was made from. */
export function hashesOf(row: Pick<NewMedia, "sha256" | "originalSha256">): string[] {
  return row.originalSha256 ? [row.sha256, row.originalSha256] : [row.sha256];
}

export function createMediaStore(database: Database): MediaStore {
  return database.dialect === "sqlite"
    ? createSqliteMediaStore(database.db)
    : createPostgresMediaStore(database.db);
}
