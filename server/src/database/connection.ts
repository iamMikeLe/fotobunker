import BetterSqlite3 from "better-sqlite3";
import { drizzle as drizzleSqlite, type BetterSQLite3Database } from "drizzle-orm/better-sqlite3";
import { drizzle as drizzlePostgres, type NodePgDatabase } from "drizzle-orm/node-postgres";
import pg from "pg";

export type Database =
  | { dialect: "sqlite"; db: BetterSQLite3Database; close: () => Promise<void> }
  | { dialect: "postgres"; db: NodePgDatabase; pool: pg.Pool; close: () => Promise<void> };

export function isPostgresUrl(target: string): boolean {
  return target.startsWith("postgres://") || target.startsWith("postgresql://");
}

/** How long a query waits for a free connection, or a new one to open, before it fails. */
const connectionTimeoutMs = 10_000;
/** How long one statement may run. Migrations lift it; see `migrateDatabase`. */
const statementTimeoutMs = 60_000;

function reportPoolError(error: Error): void {
  console.error("database: idle connection failed:", error.message);
}

/**
 * Opens the database the caller names: a `postgres://` or `postgresql://` URL, or otherwise the
 * path of a SQLite file (created when missing). `onError` receives errors from idle Postgres
 * connections; the pool reconnects on the next query. Call `migrateDatabase` before using it.
 */
export function openDatabase(
  target: string,
  onError: (error: Error) => void = reportPoolError,
): Database {
  if (isPostgresUrl(target)) {
    const pool = new pg.Pool({
      connectionString: target,
      connectionTimeoutMillis: connectionTimeoutMs,
      statement_timeout: statementTimeoutMs,
    });
    // An idle connection the server drops emits "error"; without a listener Node would crash.
    pool.on("error", onError);
    return { dialect: "postgres", db: drizzlePostgres(pool), pool, close: () => pool.end() };
  }
  const sqlite = new BetterSqlite3(target);
  sqlite.pragma("journal_mode = WAL");
  sqlite.pragma("foreign_keys = ON");
  return {
    dialect: "sqlite",
    db: drizzleSqlite(sqlite),
    close: () => {
      sqlite.close();
      return Promise.resolve();
    },
  };
}
