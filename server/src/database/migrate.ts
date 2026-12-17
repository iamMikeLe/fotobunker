import { fileURLToPath } from "node:url";
import { migrate as migrateSqlite } from "drizzle-orm/better-sqlite3/migrator";
import { migrate as migratePostgres } from "drizzle-orm/node-postgres/migrator";
import type { Database } from "./connection.js";

const sqliteFolder = fileURLToPath(new URL("./migrations/sqlite", import.meta.url));
const postgresFolder = fileURLToPath(new URL("./migrations/postgres", import.meta.url));

/** Applies the migrations that have not run yet. Running it again changes nothing. */
export async function migrateDatabase(database: Database): Promise<void> {
  if (database.dialect === "sqlite") {
    migrateSqlite(database.db, { migrationsFolder: sqliteFolder });
  } else {
    await migratePostgres(database.db, { migrationsFolder: postgresFolder });
  }
}
