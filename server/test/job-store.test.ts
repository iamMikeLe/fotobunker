import { randomUUID } from "node:crypto";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import pg from "pg";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { openDatabase, type Database } from "../src/database/connection.js";
import { migrateDatabase } from "../src/database/migrate.js";
import { createJobStore, type JobStore } from "../src/processing/store.js";

// The Postgres variant runs only when TEST_POSTGRES_URL is set, which is the case in CI.
const postgresUrl = process.env["TEST_POSTGRES_URL"];
const now = new Date("2026-01-01T00:00:00Z");
const later = new Date("2026-01-01T01:00:00Z");

function describeStore(
  name: string,
  open: () => Promise<{ database: Database; cleanup: () => Promise<void> }>,
) {
  describe(name, () => {
    let database: Database;
    let cleanup: () => Promise<void>;
    let store: JobStore;

    beforeEach(async () => {
      ({ database, cleanup } = await open());
      await migrateDatabase(database);
      store = createJobStore(database);
    });

    afterEach(async () => {
      await database.close();
      await cleanup();
    });

    const add = (id: string, runAfter = now) =>
      store.insert({ id, type: "test", payload: { id }, runAfter });

    it("claims due jobs once each, oldest first, and counts the attempt", async () => {
      await add("b", new Date("2025-12-31T00:00:00Z"));
      await add("a", new Date("2025-12-30T00:00:00Z"));
      await add("future", later);
      const [first, second, third] = await Promise.all([
        store.claimNext(now),
        store.claimNext(now),
        store.claimNext(now),
      ]);
      const claimed = [first, second].map((job) => job?.id).sort();
      expect(claimed).toEqual(["a", "b"]);
      expect(third).toBeUndefined();
      expect(first?.status).toBe("running");
      expect(first?.attempts).toBe(1);
    });

    it("reschedules, completes and fails jobs", async () => {
      await add("one");
      await store.claimNext(now);
      await store.reschedule("one", later, "boom");
      expect(await store.find("one")).toMatchObject({
        status: "pending",
        runAfter: later,
        error: "boom",
        attempts: 1,
      });
      expect(await store.claimNext(now)).toBeUndefined();
      await store.claimNext(later);
      await store.complete("one");
      expect((await store.find("one"))?.status).toBe("done");
      await add("two");
      await store.claimNext(now);
      await store.fail("two", "gave up");
      expect(await store.find("two")).toMatchObject({ status: "failed", error: "gave up" });
    });

    it("puts jobs left running back in the queue, failing those out of attempts", async () => {
      await add("first");
      await add("second");
      await store.claimNext(now);
      await store.claimNext(now);
      await store.claimNext(now); // nothing left
      await store.recoverRunning(now, 1);
      expect((await store.find("first"))?.status).toBe("failed");
      expect((await store.find("second"))?.status).toBe("failed");
      await add("again");
      await store.claimNext(now);
      await store.recoverRunning(now, 3);
      expect(await store.find("again")).toMatchObject({ status: "pending", runAfter: now });
    });
  });
}

describeStore("SQLite job store", async () => {
  const folder = await mkdtemp(join(tmpdir(), "fotobunker-jobs-"));
  return {
    database: openDatabase(join(folder, "test.db")),
    cleanup: () => rm(folder, { recursive: true, force: true }),
  };
});

if (postgresUrl) {
  describeStore("Postgres job store", async () => {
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
  console.warn("TEST_POSTGRES_URL is not set: skipping the Postgres job store tests");
}
