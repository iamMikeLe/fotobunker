import { readdir, rm, stat } from "node:fs/promises";
import { join } from "node:path";
import type { FileStore } from "@tus/file-store";
import { claimUpload } from "./complete.js";

/** Same as the tus expiry: the time a client has to finish an upload. */
const windowMs = 24 * 60 * 60 * 1000;
const entryPattern = /^([0-9a-f]{32})(\.json)?$/;

export interface StaleUploadOptions {
  datastore: FileStore;
  /** The folder tus keeps its files in. */
  directory: string;
  now: Date;
  /** Called with the id of an upload that could not be removed and the error code, never a path. */
  onFailed: (id: string, code: string | undefined) => void;
}

/** The modification time, or undefined when the file does not exist. Any other error is thrown. */
async function modifiedAt(path: string): Promise<number | undefined> {
  try {
    return (await stat(path)).mtimeMs;
  } catch (error) {
    if (error instanceof Error && "code" in error && error.code === "ENOENT") return undefined;
    throw error;
  }
}

/**
 * When the upload stopped being something a client can finish, or undefined when it still can:
 * - bytes and info file, all bytes received: the later of its creation and the arrival of the last
 *   byte (the bytes file's modification time), so a slow upload that only just arrived in full
 *   keeps its 24 hours for the client's retry of the completion;
 * - bytes and info file, not all received: tus expires it, not this (a phone that comes back after
 *   24 hours since creation gets 410 and starts over);
 * - bytes without an info file, or an info file without bytes (or one tus cannot read): the
 *   later modification time of what is there.
 */
async function lastChance(options: StaleUploadOptions, id: string): Promise<number | undefined> {
  const bytes = await modifiedAt(join(options.directory, id));
  const info = await modifiedAt(join(options.directory, `${id}.json`));
  if (bytes !== undefined && info !== undefined) {
    const upload = await options.datastore.getUpload(id).catch(() => undefined);
    if (upload === undefined) return Math.max(bytes, info);
    if (upload.size === undefined || upload.offset !== upload.size) return undefined;
    const created = upload.creation_date ? Date.parse(upload.creation_date) : 0;
    return Math.max(created, bytes);
  }
  return bytes ?? info;
}

/**
 * Removes the uploads a client can no longer finish and tus does not expire: those received in
 * full but never completed, and files left without their partner. The bytes and the info file go
 * together, the bytes first. An upload being completed right now is skipped. A removal that fails
 * is reported and the others go on; so does a file that cannot be inspected (any error but a missing
 * file), which is left alone. Resolves to the number of uploads removed.
 */
export async function removeStaleUploads(options: StaleUploadOptions): Promise<number> {
  const ids = new Set<string>();
  for (const name of await readdir(options.directory)) {
    const id = entryPattern.exec(name)?.[1];
    if (id !== undefined) ids.add(id);
  }
  let removed = 0;
  for (const id of ids) {
    const release = claimUpload(id);
    if (release === undefined) continue;
    try {
      const last = await lastChance(options, id);
      if (last === undefined || last + windowMs >= options.now.getTime()) continue;
      await rm(join(options.directory, id), { force: true });
      await rm(join(options.directory, `${id}.json`), { force: true });
      removed += 1;
    } catch (error) {
      options.onFailed(
        id,
        error instanceof Error && "code" in error ? String(error.code) : undefined,
      );
    } finally {
      release();
    }
  }
  return removed;
}
