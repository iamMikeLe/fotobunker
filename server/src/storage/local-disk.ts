import { randomUUID } from "node:crypto";
import { createReadStream, createWriteStream } from "node:fs";
import { lstat, mkdir, realpath, rename, unlink } from "node:fs/promises";
import { dirname, sep } from "node:path";
import type { Readable } from "node:stream";
import { pipeline } from "node:stream/promises";
import { resolveInside, StoragePathError } from "./paths.js";
import type { ByteRange, Storage } from "./storage.js";

/** The only top-level folders keys may use: media in `library/`, rebuildable thumbnails in `cache/`. */
const allowedFolders = new Set(["library", "cache"]);

/** Stores files below `dataDirectory`. Writes go to a temporary file in the same folder, then are renamed. */
export function createLocalDiskStorage(dataDirectory: string): Storage {
  async function locate(key: string): Promise<string> {
    const path = resolveInside(dataDirectory, key);
    const [folder, ...rest] = key.split("/");
    if (!folder || !allowedFolders.has(folder) || rest.length === 0) {
      throw new StoragePathError("Storage path must be below library/ or cache/");
    }
    await assertNoSymlinkEscape(dataDirectory, path);
    return path;
  }

  return {
    async write(key, content) {
      const path = await locate(key);
      await mkdir(dirname(path), { recursive: true });
      await assertNoSymlinkEscape(dataDirectory, path);
      const temporaryPath = `${path}.${randomUUID()}.tmp`;
      try {
        await pipeline(content, createWriteStream(temporaryPath, { flags: "wx", mode: 0o600 }));
        const { size } = await lstat(temporaryPath);
        await rename(temporaryPath, path);
        return { bytes: size };
      } catch (error) {
        await unlink(temporaryPath).catch(() => undefined);
        throw error;
      }
    },

    async read(key, range?: ByteRange): Promise<Readable> {
      const path = await locate(key);
      const info = await lstat(path);
      if (!info.isFile()) throw new StoragePathError("Storage path is not a regular file");
      return createReadStream(path, range ? { start: range.start, end: range.end } : undefined);
    },

    async stat(key) {
      const path = await locate(key);
      try {
        const info = await lstat(path);
        return info.isFile() ? { bytes: info.size } : undefined;
      } catch (error) {
        if (isMissing(error)) return undefined;
        throw error;
      }
    },

    async delete(key) {
      const path = await locate(key);
      try {
        await unlink(path);
      } catch (error) {
        if (!isMissing(error)) throw error;
      }
    },
  };
}

/** Follows symlinks on the nearest existing folder and refuses when it ends up outside the data folder. */
async function assertNoSymlinkEscape(dataDirectory: string, path: string): Promise<void> {
  const realRoot = await realpath(dataDirectory);
  let existing = dirname(path);
  for (;;) {
    try {
      const real = await realpath(existing);
      if (real !== realRoot && !real.startsWith(realRoot + sep)) {
        throw new StoragePathError("Storage path leaves the data folder");
      }
      return;
    } catch (error) {
      if (!isMissing(error)) throw error;
      existing = dirname(existing);
    }
  }
}

function isMissing(error: unknown): boolean {
  return (
    error instanceof Error &&
    "code" in error &&
    (error.code === "ENOENT" || error.code === "ENOTDIR")
  );
}
