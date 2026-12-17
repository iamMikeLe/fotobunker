import { access } from "node:fs/promises";
import BetterSqlite3 from "better-sqlite3";

/**
 * Copies a SQLite database with SQLite's online backup, so the copy is consistent even while the
 * server is writing. Refuses to overwrite an existing file.
 */
export async function backupSqliteDatabase(databasePath: string, destination: string) {
  const exists = await access(destination).then(
    () => true,
    () => false,
  );
  if (exists) throw new Error(`${destination} already exists; choose a new file name`);
  const source = new BetterSqlite3(databasePath, { fileMustExist: true });
  try {
    await source.backup(destination);
  } finally {
    source.close();
  }
}
