import { randomUUID } from "node:crypto";
import pg from "pg";
import { describe } from "vitest";
import { createTestApp, type TestApp } from "./app.js";

const postgresUrl = process.env["TEST_POSTGRES_URL"];

/** Opens a test app on a fresh database; `close` also drops a temporary Postgres database. */
export type OpenTestApp = () => Promise<TestApp>;

async function openOnPostgres(baseUrl: string): Promise<TestApp> {
  const name = `fotobunker_test_${randomUUID().replaceAll("-", "")}`;
  const admin = new pg.Client({ connectionString: baseUrl });
  await admin.connect();
  await admin.query(`create database ${name}`);
  const url = new URL(baseUrl);
  url.pathname = `/${name}`;
  const testApp = await createTestApp({ environment: { DATABASE_URL: url.toString() } });
  return {
    ...testApp,
    close: async () => {
      await testApp.close();
      await admin.query(`drop database ${name} with (force)`);
      await admin.end();
    },
  };
}

/**
 * Runs `define` once for SQLite and, when `TEST_POSTGRES_URL` is set (as in CI), once for Postgres.
 * Tests written inside must not touch the database except through the app or its stores.
 */
export function describeOnEachDatabase(name: string, define: (open: OpenTestApp) => void): void {
  describe(`${name} (SQLite)`, () => {
    define(() => createTestApp());
  });
  if (postgresUrl) {
    describe(`${name} (Postgres)`, () => {
      define(() => openOnPostgres(postgresUrl));
    });
  } else {
    console.warn(`TEST_POSTGRES_URL is not set: skipping the Postgres run of "${name}"`);
  }
}
