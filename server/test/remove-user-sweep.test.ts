import { rm } from "node:fs/promises";
import { PassThrough } from "node:stream";
import { afterEach, describe, expect, it, vi } from "vitest";
import { createUserStore } from "../src/users/store.js";
import { createTestApp, type TestApp } from "./helpers/app.js";
import { addUser, seedMedia } from "./helpers/library.js";
import { day } from "./helpers/removal.js";

const opened: TestApp[] = [];

afterEach(async () => {
  vi.useRealTimers();
  for (const testApp of opened.splice(0).reverse()) await testApp.close();
});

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
  await rm(second.dataDirectory, { recursive: true, force: true });
  opened.push(second);
  return second;
}

async function removedUser(removeAfterDays = 0) {
  const first = await createTestApp();
  opened.push(first);
  await first.app.ready();
  vi.useFakeTimers({ toFake: ["Date"] });
  const ana = await addUser(first.app, "ana");
  const item = await seedMedia(first.app, ana);
  vi.setSystemTime(Date.now() + removeAfterDays * day);
  const removed = await first.app.inject({
    method: "DELETE",
    url: `/api/v1/admin/users/${ana.id}`,
    headers: { authorization: await first.adminAuthorization() },
  });
  expect(removed.statusCode).toBe(200);
  await first.app.close();
  return { first, ana, item };
}

const exists = (testApp: TestApp, id: string) =>
  createUserStore(testApp.app.database)
    .findUserById(id)
    .then((user) => user !== undefined);

describe("the deletion of removed users while the server runs", { timeout: 60_000 }, () => {
  it("deletes a user whose 30 days are over at the next start, and not one day earlier", async () => {
    const { first, ana, item } = await removedUser();
    vi.setSystemTime(Date.now() + 29 * day);
    const early = await reopen(first);
    await early.app.ready();
    await new Promise((resolve) => setTimeout(resolve, 200));
    expect(await exists(early, ana.id)).toBe(true);
    expect(await early.app.storage.stat(item.path)).toBeDefined();
    await early.app.close();

    vi.setSystemTime(Date.now() + 2 * day);
    const late = await reopen(first);
    await late.app.ready();

    await vi.waitFor(async () => {
      expect(await exists(late, ana.id)).toBe(false);
    });
    expect(await late.app.storage.stat(item.path)).toBeUndefined();
  });

  it("deletes a removed user every hour while the server runs", async () => {
    const { first, ana } = await removedUser();
    vi.setSystemTime(Date.now() + 29 * day);
    vi.useFakeTimers({ toFake: ["Date", "setInterval", "clearInterval"] });
    vi.setSystemTime(Date.now());
    const running = await reopen(first);
    await running.app.ready();
    vi.setSystemTime(Date.now() + 2 * day);

    await vi.advanceTimersByTimeAsync(60 * 60 * 1000);

    await vi.waitFor(async () => {
      expect(await exists(running, ana.id)).toBe(false);
    });
  });

  it("logs a user it could not delete by id and code only, and tries again at the next start", async () => {
    const { first, ana, item } = await removedUser();
    vi.setSystemTime(Date.now() + 31 * day);
    const log = new PassThrough();
    let logged = "";
    log.on("data", (chunk: Buffer) => {
      logged += chunk.toString();
    });
    const second = await reopen(first, log);
    second.app.storage.delete = () =>
      Promise.reject(Object.assign(new Error(`cannot remove ${item.path}`), { code: "EIO" }));
    await second.app.ready();
    await vi.waitFor(() => {
      expect(logged).toContain("deleting a removed user failed");
    });
    const line = logged
      .split("\n")
      .find((entry) => entry.includes("deleting a removed user failed"));
    expect(JSON.parse(line ?? "{}")).toMatchObject({ userId: ana.id, code: "EIO" });
    expect(logged).not.toContain(item.path);
    expect(await exists(second, ana.id)).toBe(true);
    await second.app.close();

    const third = await reopen(first);
    await third.app.ready();
    await vi.waitFor(async () => {
      expect(await exists(third, ana.id)).toBe(false);
    });
  });
});
