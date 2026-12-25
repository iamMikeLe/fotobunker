import type { Database } from "../database/connection.js";
import type { Media } from "../database/types.js";
import type { Cursor } from "../media/cursor.js";
import { createPostgresAlbumStore } from "./store.postgres.js";
import { createSqliteAlbumStore } from "./store.sqlite.js";

/** An album with what the list shows. Trashed media is not counted and never the cover. */
export interface AlbumSummary {
  id: string;
  name: string;
  /** The chosen cover when it is in the album and not trashed, else the newest item, else null. */
  coverMediaId: string | null;
  mediaCount: number;
  createdAt: Date;
}

/** The queries behind albums, the same on SQLite and Postgres. Every call is scoped to the album's owner. */
export interface AlbumStore {
  create: (album: { id: string; userId: string; name: string; createdAt: Date }) => Promise<void>;
  /** The user's albums, newest first. */
  list: (userId: string) => Promise<AlbumSummary[]>;
  /** Undefined for an unknown id or somebody else's album. */
  find: (userId: string, id: string) => Promise<AlbumSummary | undefined>;
  /**
   * Renames and/or sets the cover (null goes back to the newest item), all or nothing. The cover
   * has to be in the album.
   */
  update: (
    userId: string,
    id: string,
    changes: { name?: string | undefined; coverMediaId?: string | null | undefined },
  ) => Promise<"ok" | "no_album" | "not_in_album">;
  /** Deletes the album and its memberships, never the media. False when the user has no such album. */
  delete: (userId: string, id: string) => Promise<boolean>;
  /**
   * Adds the user's media, ignoring items already in the album. Adds nothing unless the album and
   * every item are the user's. Trashed items can be added; they stay hidden until restored.
   */
  addMedia: (
    userId: string,
    id: string,
    mediaIds: string[],
    now: Date,
  ) => Promise<"ok" | "no_album" | "no_media">;
  /** Removes one item, and clears it as the cover. False when the user has no such album. */
  removeMedia: (userId: string, id: string, mediaId: string) => Promise<boolean>;
  /**
   * Removes many items at once and clears the cover if it is one of them. Ids not in the album are
   * ignored. False when the user has no such album.
   */
  removeManyMedia: (userId: string, id: string, mediaIds: string[]) => Promise<boolean>;
  /** The album's items not in the trash, newest `takenAt` first; undefined when the user has no such album. */
  listMedia: (
    userId: string,
    id: string,
    page: { before?: Cursor | undefined; limit: number },
  ) => Promise<Media[] | undefined>;
}

export function createAlbumStore(database: Database): AlbumStore {
  return database.dialect === "sqlite"
    ? createSqliteAlbumStore(database.db)
    : createPostgresAlbumStore(database.db);
}
