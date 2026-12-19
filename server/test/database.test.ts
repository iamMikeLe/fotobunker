import { randomUUID } from "node:crypto";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { sql } from "drizzle-orm";
import pg from "pg";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { openDatabase, type Database } from "../src/database/connection.js";
import { migrateDatabase } from "../src/database/migrate.js";
import * as postgresSchema from "../src/database/schema.postgres.js";
import * as sqliteSchema from "../src/database/schema.sqlite.js";
import type { NewMedia, NewUser } from "../src/database/types.js";

const postgresUrl = process.env["TEST_POSTGRES_URL"];

function user(username: string): NewUser {
  return {
    id: randomUUID(),
    username,
    passwordHash: "hash",
    role: "user",
    createdAt: new Date("2025-01-01T00:00:00Z"),
  };
}

function media(userId: string, sha256: string): NewMedia {
  return {
    id: randomUUID(),
    userId,
    kind: "photo",
    path: `${userId}/2025/01/${sha256}.webp`,
    sha256,
    bytes: 1000,
    width: 800,
    height: 600,
    takenAt: new Date("2025-01-02T10:00:00Z"),
    mime: "image/webp",
    createdAt: new Date("2025-01-02T10:05:00Z"),
  };
}

async function insertUser(database: Database, row: NewUser): Promise<void> {
  if (database.dialect === "sqlite") database.db.insert(sqliteSchema.users).values(row).run();
  else await database.db.insert(postgresSchema.users).values(row);
}

async function insertMedia(database: Database, row: NewMedia): Promise<void> {
  if (database.dialect === "sqlite") database.db.insert(sqliteSchema.media).values(row).run();
  else await database.db.insert(postgresSchema.media).values(row);
}

async function appliedMigrations(database: Database): Promise<number> {
  if (database.dialect === "sqlite") {
    const rows = database.db.all(sql`select id from __drizzle_migrations`);
    return rows.length;
  }
  const result = await database.db.execute(sql`select id from drizzle.__drizzle_migrations`);
  return result.rows.length;
}

/** The behaviour every database must have, whatever the dialect. */
function describeDatabase(
  name: string,
  open: () => Promise<{ database: Database; cleanup: () => Promise<void> }>,
) {
  describe(name, () => {
    let database: Database;
    let cleanup: () => Promise<void>;

    beforeEach(async () => {
      ({ database, cleanup } = await open());
    });

    afterEach(async () => {
      await database.close();
      await cleanup();
    });

    it("applies the migrations, and a second run changes nothing", async () => {
      await migrateDatabase(database);
      const first = await appliedMigrations(database);
      expect(first).toBeGreaterThan(0);

      const owner = user("alice");
      await insertUser(database, owner);
      await migrateDatabase(database);

      expect(await appliedMigrations(database)).toBe(first);
      await expect(insertUser(database, user("alice"))).rejects.toThrow();
    });

    it("rejects a second media row with the same sha256 for the same user", async () => {
      await migrateDatabase(database);
      const alice = user("alice");
      const bob = user("bob");
      await insertUser(database, alice);
      await insertUser(database, bob);

      await insertMedia(database, media(alice.id, "a".repeat(64)));
      await expect(insertMedia(database, media(alice.id, "a".repeat(64)))).rejects.toThrow();
      await expect(insertMedia(database, media(bob.id, "a".repeat(64)))).resolves.toBeUndefined();
    });
  });
}

describeDatabase("SQLite", async () => {
  const directory = await mkdtemp(join(tmpdir(), "fotobunker-db-test-"));
  return {
    database: openDatabase(join(directory, "fotobunker.db")),
    cleanup: () => rm(directory, { recursive: true, force: true }),
  };
});

describe("Postgres", () => {
  it("is configured wherever the checks run in CI", () => {
    // The check job sets TEST_POSTGRES_URL, so a missing value there is a failure, not a skip.
    if (process.env["CI"]) expect(postgresUrl).toBeTruthy();
  });
});

/** A throwaway database per test: the migrator keeps its bookkeeping outside any one schema. */
async function createPostgresDatabase(baseUrl: string) {
  const name = `fotobunker_test_${randomUUID().replaceAll("-", "")}`;
  const admin = new pg.Client({ connectionString: baseUrl });
  await admin.connect();
  await admin.query(`create database ${name}`);
  const url = new URL(baseUrl);
  url.pathname = `/${name}`;
  return {
    admin,
    name,
    url: url.toString(),
    // Call after the pool is closed: wait (bounded) for its backends to go, then drop.
    drop: async () => {
      const deadline = Date.now() + 5000;
      for (;;) {
        const { rows } = await admin.query("select 1 from pg_stat_activity where datname = $1", [
          name,
        ]);
        if (rows.length === 0 || Date.now() > deadline) break;
        await new Promise((resolve) => setTimeout(resolve, 50));
      }
      await admin.query(`drop database ${name}`);
      await admin.end();
    },
  };
}

if (postgresUrl) {
  describeDatabase("Postgres", async () => {
    const created = await createPostgresDatabase(postgresUrl);
    return { database: openDatabase(created.url), cleanup: created.drop };
  });

  describe("Postgres timeouts", () => {
    it("limits how long a connection and a statement may take, but not the migrations", async () => {
      const created = await createPostgresDatabase(postgresUrl);
      const database = openDatabase(created.url);
      try {
        if (database.dialect !== "postgres") throw new Error("expected a Postgres database");
        const shown = await database.db.execute(sql`show statement_timeout`);
        expect(shown.rows[0]?.["statement_timeout"]).toBe("1min");
        expect(database.pool.options.connectionTimeoutMillis).toBe(10_000);
        // A slow migration must not be cut off: the setting is lifted for them only.
        await migrateDatabase(database);
        const after = await database.db.execute(sql`show statement_timeout`);
        expect(after.rows[0]?.["statement_timeout"]).toBe("1min");
      } finally {
        await database.close();
        await created.drop();
      }
    });
  });

  describe("Postgres connection loss", () => {
    it("reports a dropped idle connection and keeps serving queries", async () => {
      const created = await createPostgresDatabase(postgresUrl);
      const errors: Error[] = [];
      const database = openDatabase(created.url, (error) => {
        errors.push(error);
      });
      try {
        if (database.dialect !== "postgres") throw new Error("expected a Postgres database");
        const pid = (await database.db.execute(sql`select pg_backend_pid() as pid`)).rows[0]?.[
          "pid"
        ];
        await created.admin.query("select pg_terminate_backend($1)", [pid]);
        await vi.waitFor(() => {
          expect(errors).toHaveLength(1);
        });

        const result = await database.db.execute(sql`select 1 as one`);
        expect(result.rows[0]?.["one"]).toBe(1);
      } finally {
        await database.close();
        await created.drop();
      }
    });
  });
} else {
  console.warn("TEST_POSTGRES_URL is not set: skipping the Postgres database tests");
}
