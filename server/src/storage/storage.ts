import type { Readable } from "node:stream";

/** Thrown when a byte range is negative, reversed or not whole numbers. */
export class StorageRangeError extends Error {}

/** Thrown when a write would replace an existing library file. */
export class StorageConflictError extends Error {}

/** An inclusive byte range, as in an HTTP `Range` header. Without `end` it runs to the end of the file. */
export interface ByteRange {
  start: number;
  end?: number;
}

/**
 * Where media files and thumbnails live. A key is a relative path such as
 * `library/<username>/<yyyy>/<mm>/<file>`; build library keys with `buildMediaPath`.
 * The local disk driver is the only one today; an S3 driver can implement the same interface.
 */
export interface Storage {
  /**
   * Stores the stream under the key; the file appears complete or not at all.
   * Library files are never overwritten (rejects with `StorageConflictError`); `cache/` files are replaced.
   */
  write(key: string, content: Readable): Promise<{ bytes: number }>;
  /** Rejects with `StorageRangeError` for an invalid range, and when the file does not exist. */
  read(key: string, range?: ByteRange): Promise<Readable>;
  /** Resolves to `undefined` when the file does not exist. */
  stat(key: string): Promise<{ bytes: number } | undefined>;
  /** Deleting a file that does not exist is not an error. */
  delete(key: string): Promise<void>;
  /**
   * Removes the folder at the key if it is empty; never removes a file or anything inside it, and a
   * folder that is missing or not empty is left alone without an error.
   */
  removeEmptyFolder?(key: string): Promise<void>;
  /** The names of the folders directly inside the folder at the key; symlinks are not folders here, and a missing folder has none. */
  listFolders?(key: string): Promise<string[]>;
  /**
   * Drivers whose files are on a local disk: the absolute path of an existing file, for tools that
   * need a seekable file (ffmpeg). Read it, never write it. Rejects when the key is not a file.
   */
  localPath?(key: string): Promise<string>;
}
