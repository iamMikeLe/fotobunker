import { randomUUID } from "node:crypto";
import { dirname } from "node:path";
import { link, rm } from "node:fs/promises";
import BetterSqlite3 from "better-sqlite3";

/**
 * Copies a SQLite database with SQLite's online backup, so the copy is consistent even while the
 * server is writing. The copy is written under a temporary name and linked to `destination` only
 * when complete, so a failed backup leaves nothing behind. Refuses to overwrite an existing file.
 * `onProgress` runs between copy steps (tests use it to write during the backup).
 */
export async function backupSqliteDatabase(
  databasePath: string,
  destination: string,
  onProgress?: () => void,
) {
  const temporary = `${destination}.${randomUUID()}.partial`;
  const source = new BetterSqlite3(databasePath, { fileMustExist: true });
  try {
    await source.backup(temporary, {
      progress: () => {
        onProgress?.();
        return 100;
      },
    });
    await link(temporary, destination).catch((error: unknown) => {
      if (error instanceof Error && "code" in error) {
        if (error.code === "EEXIST") {
          throw new Error(`${destination} already exists; choose a new file name`);
        }
        if (error.code === "EPERM" || error.code === "ENOTSUP") {
          throw new Error(
            `The filesystem of ${dirname(destination)} does not support hard links; choose a folder on the data volume`,
          );
        }
      }
      throw error;
    });
  } finally {
    source.close();
    await rm(temporary, { force: true });
  }
}
