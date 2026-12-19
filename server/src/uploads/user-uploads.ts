import { readdir, readFile, rm } from "node:fs/promises";
import { join } from "node:path";
import { claimUpload } from "./complete.js";

const infoPattern = /^([0-9a-f]{32})\.json$/;

/** The user an upload belongs to, from its info file; undefined when the file cannot be read. */
async function ownerOf(path: string): Promise<string | undefined> {
  try {
    const info: unknown = JSON.parse(await readFile(path, "utf8"));
    if (typeof info !== "object" || info === null || !("metadata" in info)) return undefined;
    const { metadata } = info;
    if (typeof metadata !== "object" || metadata === null || !("user_id" in metadata)) {
      return undefined;
    }
    return typeof metadata.user_id === "string" ? metadata.user_id : undefined;
  } catch {
    return undefined;
  }
}

/**
 * Removes the unfinished uploads of one user from the folder tus keeps its files in: the bytes
 * first, then the info file that names the owner, so a failure in between is found again. Throws
 * when an upload is being completed right now or a file cannot be removed; run it again later.
 */
export async function removeUploadsOf(directory: string, userId: string): Promise<void> {
  for (const name of await readdir(directory)) {
    const id = infoPattern.exec(name)?.[1];
    if (id === undefined || (await ownerOf(join(directory, name))) !== userId) continue;
    const release = claimUpload(id);
    if (release === undefined) throw new Error("An upload is being completed");
    try {
      await rm(join(directory, id), { force: true });
      await rm(join(directory, name), { force: true });
    } finally {
      release();
    }
  }
}
