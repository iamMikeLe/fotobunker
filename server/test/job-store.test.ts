import { randomUUID } from "node:crypto";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { sql } from "drizzle-orm";
import pg from "pg";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { openDatabase, type Database } from "../src/database/connection.js";
import { migrateDatabase } from "../src/database/migrate.js";
import { jobs } from "../src/database/schema.sqlite.js";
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

    it("tells whether a media item has an active job, a failed latest job, or none", async () => {
      const types = ["photo-derivatives"];
      const addFor = (id: string, mediaId: string, runAfter: Date) =>
        store.insert({ id, type: types[0] ?? "", payload: { mediaId }, runAfter });
      expect(await store.mediaJobState("m1", types)).toBe("none");
      await addFor("j1", "m1", now);
      expect(await store.mediaJobState("m1", types)).toBe("active");
      expect(await store.mediaJobState("m2", types)).toBe("none");
      await store.fail("j1", "bad");
      expect(await store.mediaJobState("m1", types)).toBe("failed");
      await store.insert({ id: "j2", type: "other", payload: { mediaId: "m1" }, runAfter: later });
      expect(await store.mediaJobState("m1", types)).toBe("failed");
      await addFor("j3", "m1", later);
      await store.complete("j3");
      expect(await store.mediaJobState("m1", types)).toBe("none");
    });

    it("hands each due job to one claimer when claims run in parallel", async () => {
      await add("a", new Date("2025-12-30T00:00:00Z"));
      await add("b", new Date("2025-12-31T00:00:00Z"));
      await add("future", later);
      // On Postgres these race on separate connections, so which call gets which job is arbitrary.
      const results = await Promise.all([
        store.claimNext(now),
        store.claimNext(now),
        store.claimNext(now),
      ]);
      const claimed = results.filter((job) => job !== undefined);
      expect(claimed.map((job) => job.id).sort()).toEqual(["a", "b"]);
      expect(results.filter((job) => job === undefined)).toHaveLength(1);
      for (const job of claimed) expect(job).toMatchObject({ status: "running", attempts: 1 });
    });

    it("claims the job that has waited longest first", async () => {
      await add("newer", new Date("2025-12-31T00:00:00Z"));
      await add("older", new Date("2025-12-30T00:00:00Z"));
      expect((await store.claimNext(now))?.id).toBe("older");
      expect((await store.claimNext(now))?.id).toBe("newer");
      expect(await store.claimNext(now)).toBeUndefined();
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

    it("removes done jobs older than the cutoff and keeps everything else", async () => {
      const old = new Date("2025-01-01T00:00:00Z");
      const recent = new Date("2025-12-31T00:00:00Z");
      const cutoff = new Date("2025-06-01T00:00:00Z");
      for (const [id, runAfter] of [
        ["old-done", old],
        ["old-failed", old],
        ["old-pending", old],
        ["recent-done", recent],
      ] as const) {
        await add(id, runAfter);
      }
      await store.claimNext(now);
      await store.claimNext(now);
      await store.claimNext(now);
      await store.claimNext(now);
      await store.complete("old-done");
      await store.fail("old-failed", "bad");
      await store.complete("recent-done");
      await store.reschedule("old-pending", old, "later");
      expect(await store.removeDoneBefore(cutoff)).toBe(1);
      expect(await store.find("old-done")).toBeUndefined();
      for (const id of ["old-failed", "old-pending", "recent-done"]) {
        expect(await store.find(id), id).toBeDefined();
      }
      expect(await store.removeDoneBefore(cutoff)).toBe(0);
    });

    it("looks up the jobs of a media item through the index on SQLite", () => {
      if (database.dialect !== "sqlite") return;
      const plan = database.db
        .all<{ detail: string }>(
          sql`explain query plan select id from jobs where json_extract(${jobs.payload}, '$.mediaId') = 'm1'`,
        )
        .map((row) => row.detail)
        .join("\n");
      expect(plan).toContain("jobs_media_id_idx");
    });

    it("indexes the jobs of a media item", async () => {
      const names: string[] =
        database.dialect === "sqlite"
          ? database.db
              .all<{ name: string }>(sql`select name from sqlite_master where tbl_name = 'jobs'`)
              .map((row) => row.name)
          : (
              await database.db.execute<{ name: string }>(
                sql`select indexname as name from pg_indexes where tablename = 'jobs'`,
              )
            ).rows.map((row) => row.name);
      expect(names).toContain("jobs_media_id_idx");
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
