import { randomUUID } from "node:crypto";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { sql } from "drizzle-orm";
import pg from "pg";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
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

if (postgresUrl) {
  describeDatabase("Postgres", async () => {
    // A throwaway database per test: the migrator keeps its bookkeeping outside any one schema.
    const name = `fotobunker_test_${randomUUID().replaceAll("-", "")}`;
    const admin = new pg.Client({ connectionString: postgresUrl });
    await admin.connect();
    await admin.query(`create database ${name}`);
    const url = new URL(postgresUrl);
    url.pathname = `/${name}`;
    return {
      database: openDatabase(url.toString()),
      cleanup: async () => {
        await admin.query(`drop database ${name} with (force)`);
        await admin.end();
      },
    };
  });
} else {
  console.warn("TEST_POSTGRES_URL is not set: skipping the Postgres database tests");
}
