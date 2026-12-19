import { mkdir, readdir, readFile, rm, utimes, writeFile } from "node:fs/promises";
import { dirname, join } from "node:path";
import { PassThrough } from "node:stream";
import { fileURLToPath } from "node:url";
import { afterEach, describe, expect, it, vi } from "vitest";
import { sessions } from "../src/database/schema.sqlite.js";
import { createTestApp, type TestApp } from "./helpers/app.js";
import { startPhotoUpload } from "./helpers/tus.js";

const sample = join(dirname(fileURLToPath(import.meta.url)), "../../samples/photo-sdr.jpg");
const hour = 60 * 60 * 1000;
const opened: TestApp[] = [];

afterEach(async () => {
  vi.useRealTimers();
  for (const testApp of opened.splice(0).reverse()) await testApp.close();
});

async function open(options: Parameters<typeof createTestApp>[0] = {}) {
  const testApp = await createTestApp(options);
  opened.push(testApp);
  return testApp;
}

/** The same data folder and database again, as after a restart. The first app must be closed. */
async function reopen(first: TestApp, logStream?: PassThrough) {
  const second = await createTestApp({
    environment: {
      DATA_DIR: first.dataDirectory,
      DATABASE_URL: first.databasePath,
      ...(logStream ? { LOG_LEVEL: "warn" } : {}),
    },
    logStream,
  });
  // Its own empty folder; the data folder belongs to `first`.
  await rm(second.dataDirectory, { recursive: true, force: true });
  return second;
}

/** An upload whose last chunk arrived but whose completion failed on the server, so its bytes stay. */
async function failedCompletion(testApp: TestApp, authorization: string) {
  const { app } = testApp;
  const write = app.storage.write.bind(app.storage);
  app.storage.write = () => Promise.reject(new Error("disk full"));
  try {
    const upload = await startPhotoUpload(app, authorization, await readFile(sample));
    expect((await upload.finish()).statusCode).toBe(500);
    return upload.id;
  } finally {
    app.storage.write = write;
  }
}

/** Makes the upload look like it was created and finished `hours` ago. */
async function age(testApp: TestApp, id: string, hours: number) {
  const info = join(testApp.dataDirectory, "uploads", `${id}.json`);
  const content: unknown = JSON.parse(await readFile(info, "utf8"));
  const created = new Date(Date.now() - hours * hour).toISOString();
  await writeFile(
    info,
    JSON.stringify({ ...(typeof content === "object" ? content : {}), creation_date: created }),
  );
  const then = new Date(Date.now() - hours * hour);
  await utimes(join(testApp.dataDirectory, "uploads", id), then, then);
  await utimes(info, then, then);
}

const uploadFiles = async (testApp: TestApp) =>
  (await readdir(join(testApp.dataDirectory, "uploads"))).sort();

function sessionIds(testApp: TestApp): string[] {
  const { database } = testApp.app;
  if (database.dialect !== "sqlite") throw new Error("these tests use SQLite");
  return database.db
    .select()
    .from(sessions)
    .all()
    .map((row) => row.id);
}

/** Signs in again and expires every session that exists so far; the new one stays active. */
async function expireSessionsThenSignIn(testApp: TestApp) {
  const { database } = testApp.app;
  if (database.dialect !== "sqlite") throw new Error("these tests use SQLite");
  database.db
    .update(sessions)
    .set({ expiresAt: new Date(Date.now() - hour) })
    .run();
  const expired = sessionIds(testApp);
  const authorization = await testApp.adminAuthorization();
  return { expired, authorization };
}

describe("clean-up of failed uploads and expired sessions", { timeout: 60_000 }, () => {
  it("removes a stale upload and an expired session at the next start, and keeps the rest", async () => {
    const first = await open();
    await first.app.ready();
    const authorization = await first.adminAuthorization();
    const stale = await failedCompletion(first, authorization);
    const fresh = await failedCompletion(first, authorization);
    await age(first, stale, 30);
    const { expired } = await expireSessionsThenSignIn(first);
    const activeSessions = sessionIds(first).filter((id) => !expired.includes(id));
    expect(activeSessions).toHaveLength(1);
    await first.app.close();

    const second = await reopen(first);
    opened.push(second);
    await second.app.ready();

    expect(await uploadFiles(first)).toEqual([fresh, `${fresh}.json`].sort());
    expect(sessionIds(second)).toEqual(activeSessions);
  });

  it("logs an upload that could not be removed, by id and code only, and removes the others", async () => {
    const first = await open();
    await first.app.ready();
    const authorization = await first.adminAuthorization();
    const stuck = await failedCompletion(first, authorization);
    const stale = await failedCompletion(first, authorization);
    await age(first, stuck, 30);
    await age(first, stale, 30);
    await first.app.close();
    // A folder where the bytes were cannot be removed as a file.
    const bytes = join(first.dataDirectory, "uploads", stuck);
    await rm(bytes);
    await mkdir(bytes);
    await utimes(bytes, new Date(Date.now() - 30 * hour), new Date(Date.now() - 30 * hour));

    const log = new PassThrough();
    let logged = "";
    log.on("data", (chunk: Buffer) => {
      logged += chunk.toString();
    });
    const second = await reopen(first, log);
    opened.push(second);
    await second.app.ready();

    expect(await uploadFiles(first)).toEqual([stuck, `${stuck}.json`].sort());
    const line = logged
      .split("\n")
      .find((entry) => entry.includes("removing a stale upload failed"));
    expect(JSON.parse(line ?? "{}")).toMatchObject({
      uploadId: stuck,
      code: expect.any(String) as unknown,
    });
    expect(logged).not.toContain(first.dataDirectory);
  });

  it("repeats both clean-ups every hour while the server runs", async () => {
    vi.useFakeTimers({ toFake: ["setInterval", "clearInterval"] });
    const testApp = await open();
    await testApp.app.ready();
    const authorization = await testApp.adminAuthorization();
    const stale = await failedCompletion(testApp, authorization);
    await age(testApp, stale, 30);
    const { expired } = await expireSessionsThenSignIn(testApp);
    // Nothing runs before the hour is up.
    await vi.advanceTimersByTimeAsync(hour - 1000);
    expect(await uploadFiles(testApp)).toHaveLength(2);

    await vi.advanceTimersByTimeAsync(1000);

    await vi.waitFor(async () => {
      expect(await uploadFiles(testApp)).toEqual([]);
      expect(sessionIds(testApp).filter((id) => expired.includes(id))).toEqual([]);
    });
    expect(sessionIds(testApp)).toHaveLength(1);
  });
});
