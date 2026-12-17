import BetterSqlite3 from "better-sqlite3";
import { drizzle as drizzleSqlite, type BetterSQLite3Database } from "drizzle-orm/better-sqlite3";
import { drizzle as drizzlePostgres, type NodePgDatabase } from "drizzle-orm/node-postgres";
import pg from "pg";

export type Database =
  | { dialect: "sqlite"; db: BetterSQLite3Database; close: () => Promise<void> }
  | { dialect: "postgres"; db: NodePgDatabase; close: () => Promise<void> };

export function isPostgresUrl(target: string): boolean {
  return target.startsWith("postgres://") || target.startsWith("postgresql://");
}

/**
 * Opens the database the caller names: a `postgres://` or `postgresql://` URL, or otherwise the
 * path of a SQLite file (created when missing). Call `migrateDatabase` before using it.
 */
export function openDatabase(target: string): Database {
  if (isPostgresUrl(target)) {
    const pool = new pg.Pool({ connectionString: target });
    return { dialect: "postgres", db: drizzlePostgres(pool), close: () => pool.end() };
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
