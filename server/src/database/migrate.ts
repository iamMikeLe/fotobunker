import { fileURLToPath } from "node:url";
import { migrate as migrateSqlite } from "drizzle-orm/better-sqlite3/migrator";
import { migrate as migratePostgres } from "drizzle-orm/node-postgres/migrator";
import { drizzle as drizzlePostgres } from "drizzle-orm/node-postgres";
import type { Database } from "./connection.js";

const sqliteFolder = fileURLToPath(new URL("./migrations/sqlite", import.meta.url));
const postgresFolder = fileURLToPath(new URL("./migrations/postgres", import.meta.url));

/** Applies the migrations that have not run yet. Running it again changes nothing. */
export async function migrateDatabase(database: Database): Promise<void> {
  if (database.dialect === "sqlite") {
    migrateSqlite(database.db, { migrationsFolder: sqliteFolder });
  } else {
    // A migration on a large table can run for minutes: it gets its own connection without the
    // pool's statement timeout, and the connection is closed afterwards so nothing else inherits that.
    const client = await database.pool.connect();
    try {
      await client.query("set statement_timeout = 0");
      await migratePostgres(drizzlePostgres(client), { migrationsFolder: postgresFolder });
    } finally {
      client.release(true);
    }
  }
}
