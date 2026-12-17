import { resolve } from "node:path";
import { loadConfig } from "./config/config.js";
import { backupSqliteDatabase } from "./database/backup.js";
import { isPostgresUrl } from "./database/connection.js";

const usage = "Usage: fotobunker backup-db <file>";

/** Runs one command and returns the exit code. Output goes through `print`. */
export async function runCli(
  args: string[],
  environment: Record<string, string | undefined>,
  print: (message: string) => void,
): Promise<number> {
  const [command, file] = args;
  if (command !== "backup-db" || file === undefined) {
    print(usage);
    return 2;
  }
  const config = loadConfig(environment);
  if (isPostgresUrl(config.databaseUrl)) {
    print("backup-db only copies SQLite databases. For Postgres, use pg_dump.");
    return 1;
  }
  const destination = resolve(file);
  await backupSqliteDatabase(config.databaseUrl, destination);
  print(`Database copied to ${destination}`);
  return 0;
}
