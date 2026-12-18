import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { openDatabase, type Database } from "../src/database/connection.js";
import { migrateDatabase } from "../src/database/migrate.js";
import { jobs } from "../src/database/schema.sqlite.js";
import { createJobQueue, type JobHandler } from "../src/processing/queue.js";
import { createJobStore } from "../src/processing/store.js";

let folder: string;
let database: Database;

beforeEach(async () => {
  folder = await mkdtemp(join(tmpdir(), "fotobunker-queue-"));
  database = openDatabase(join(folder, "test.db"));
  await migrateDatabase(database);
});

afterEach(async () => {
  await database.close();
  await rm(folder, { recursive: true, force: true });
});

const fastRetry = { maxAttempts: 3, baseDelayMs: 0, maxDelayMs: 0 };

async function until(check: () => Promise<boolean>) {
  const deadline = Date.now() + 5000;
  while (!(await check())) {
    if (Date.now() > deadline) throw new Error("timed out");
    await new Promise((resolve) => setTimeout(resolve, 10));
  }
}

describe("job queue", () => {
  it("removes done jobs after the retention time when it starts, and keeps the rest", async () => {
    const store = createJobStore(database);
    const old = new Date(Date.now() - 10 * 24 * 60 * 60 * 1000);
    await store.insert({ id: "old-done", type: "x", payload: {}, runAfter: old });
    await store.insert({ id: "old-failed", type: "x", payload: {}, runAfter: old });
    await store.claimNext(new Date());
    await store.claimNext(new Date());
    await store.complete("old-done");
    await store.fail("old-failed", "bad");
    const queue = createJobQueue({ database, handlers: {}, doneRetentionMs: 24 * 60 * 60 * 1000 });
    await queue.start();
    await queue.stop();
    expect(await queue.find("old-done")).toBeUndefined();
    expect((await queue.find("old-failed"))?.status).toBe("failed");
  });

  it("retries a failing job until it works", async () => {
    let calls = 0;
    const flaky: JobHandler = () => {
      calls += 1;
      return calls < 3 ? Promise.reject(new Error("not yet")) : Promise.resolve();
    };
    const queue = createJobQueue({
      database,
      handlers: { flaky },
      retryPolicy: fastRetry,
      pollIntervalMs: 10,
    });
    await queue.start();
    const id = await queue.enqueue("flaky", {});
    await until(async () => (await queue.find(id))?.status === "done");
    await queue.stop();
    expect(await queue.find(id)).toMatchObject({ attempts: 3, error: null });
  });

  it("fails a job whose type has no handler", async () => {
    const queue = createJobQueue({ database, handlers: {}, pollIntervalMs: 10 });
    await queue.start();
    const id = await queue.enqueue("unknown", {});
    await until(async () => (await queue.find(id))?.status === "failed");
    await queue.stop();
    expect((await queue.find(id))?.error).toContain("unknown");
  });

  it("runs only as many jobs at once as the concurrency allows", async () => {
    let active = 0;
    let highest = 0;
    let finished = 0;
    const slow: JobHandler = async () => {
      active += 1;
      highest = Math.max(highest, active);
      await new Promise((resolve) => setTimeout(resolve, 30));
      active -= 1;
      finished += 1;
    };
    const queue = createJobQueue({
      database,
      handlers: { slow },
      concurrency: 2,
      pollIntervalMs: 10,
    });
    await queue.start();
    for (let index = 0; index < 5; index += 1) await queue.enqueue("slow", {});
    await until(() => Promise.resolve(finished === 5));
    await queue.stop();
    expect(highest).toBe(2);
  });

  it("picks up a job that a crash left running", async () => {
    if (database.dialect !== "sqlite") throw new Error("these tests open a SQLite file");
    database.db
      .insert(jobs)
      .values({
        id: "left",
        type: "work",
        payload: {},
        status: "running",
        attempts: 1,
        runAfter: new Date(),
      })
      .run();
    let ran = false;
    const queue = createJobQueue({
      database,
      handlers: {
        work: () => {
          ran = true;
          return Promise.resolve();
        },
      },
      pollIntervalMs: 10,
    });
    await queue.start();
    await until(() => Promise.resolve(ran));
    await queue.stop();
    expect((await createJobStore(database).find("left"))?.status).toBe("done");
  });

  it("aborts a job that outlasts the shutdown grace period and leaves it running", async () => {
    const stuck: JobHandler = (_job, signal) =>
      new Promise((_resolve, reject) => {
        signal.addEventListener("abort", () => {
          reject(new Error("aborted"));
        });
      });
    const queue = createJobQueue({
      database,
      handlers: { stuck },
      pollIntervalMs: 10,
      shutdownGraceMs: 20,
    });
    await queue.start();
    const id = await queue.enqueue("stuck", {});
    await until(async () => (await queue.find(id))?.status === "running");
    await queue.stop();
    expect((await queue.find(id))?.status).toBe("running");
  });
});
