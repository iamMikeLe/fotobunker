import { readdir, unlink } from "node:fs/promises";
import { join } from "node:path";

/**
 * Removes the `*.tmp` files a crash left in `library/` and `cache/`: the disk driver writes to a
 * temporary name and renames it. Call it before anything writes, at start.
 */
export async function removeStaleTemporaryFiles(dataDirectory: string): Promise<void> {
  for (const folder of ["library", "cache"]) {
    const entries = await readdir(join(dataDirectory, folder), {
      recursive: true,
      withFileTypes: true,
    }).catch(() => []);
    await Promise.all(
      entries
        .filter((entry) => entry.isFile() && entry.name.endsWith(".tmp"))
        .map((entry) => unlink(join(entry.parentPath, entry.name)).catch(() => undefined)),
    );
  }
}
