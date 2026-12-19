import { mkdir, mkdtemp, rm, stat, symlink, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { PassThrough, Readable } from "node:stream";
import { fileURLToPath } from "node:url";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { FastifyInstance } from "fastify";
import { createAuthStore } from "../src/auth/store.js";
import type { Job } from "../src/database/types.js";
import { createLibraryStore } from "../src/media/library-store.js";
import { purgeExpiredMedia } from "../src/media/trash.js";
import { createMediaHandlers } from "../src/processing/media-jobs.js";
import type { Storage } from "../src/storage/storage.js";
import { startPurgeSweep } from "../src/users/purge.js";
import { createPurgeStore, type PurgeStore } from "../src/users/purge-store.js";
import { createUserStore } from "../src/users/store.js";
import { createTestApp } from "./helpers/app.js";
import { describeOnEachDatabase } from "./helpers/databases.js";
import { seedMedia } from "./helpers/library.js";
import {
  after,
  closeOpened,
  fillLibrary,
  opened,
  purgeAt,
  setup,
  start,
  whatIsLeft,
} from "./helpers/removal.js";
import { startPhotoUpload } from "./helpers/tus.js";

afterEach(closeOpened);

const sample = join(dirname(fileURLToPath(import.meta.url)), "../../samples/photo-sdr.jpg");

/** Makes every thumbnail come back once after it was deleted, as a job that was writing meanwhile would. */
function thumbnailsComeBack(app: FastifyInstance) {
  const original = app.storage.delete.bind(app.storage);
  const returned = new Set<string>();
  app.storage.delete = async (key) => {
    await original(key);
    if (key.endsWith("/thumb.webp") && !returned.has(key)) {
      returned.add(key);
      await app.storage.write(key, Readable.from([Buffer.from("late")]));
    }
  };
}

const exists = (path: string) =>
  stat(path).then(
    () => true,
    () => false,
  );

describeOnEachDatabase("the final deletion in detail", (open) => {
  it("removes thumbnails that a job wrote while the files and rows were going", async () => {
    const { app, ana, remove } = await setup(open);
    const library = await fillLibrary(app, ana, "a".repeat(32));
    await remove(ana);
    thumbnailsComeBack(app);

    await purgeAt(app, after(31));

    expect((await whatIsLeft(app, ana, library)).files).toEqual([]);
  });

  it("does the same when the trash sweep removes an item", async () => {
    const { app, ana } = await setup(open);
    const item = await seedMedia(app, ana, { withCache: true });
    const rows = createLibraryStore(app.database);
    await rows.moveToTrash(ana.id, item.id, start);
    thumbnailsComeBack(app);

    await purgeExpiredMedia({ library: rows, storage: app.storage, now: after(31) });

    expect(await app.storage.stat(`cache/${item.id}/thumb.webp`)).toBeUndefined();
    expect(await app.storage.stat(item.path)).toBeUndefined();
  });

  it("skips a file that cannot be deleted, deletes the rest, and keeps that row and the user until it is gone", async () => {
    const { app, ana, remove } = await setup(open);
    const library = await fillLibrary(app, ana, "a".repeat(32));
    await remove(ana);
    const original = app.storage.delete.bind(app.storage);
    const stuck = library.items[0]?.path ?? "";
    app.storage.delete = (key) =>
      key === stuck
        ? Promise.reject(Object.assign(new Error(`no ${key}`), { code: "EIO" }))
        : original(key);
    const reported: (string | undefined)[] = [];

    expect(await purgeAt(app, after(31), { onFailed: (_id, code) => reported.push(code) })).toBe(0);

    expect(reported).toEqual(["EIO"]);
    const left = await whatIsLeft(app, ana, library);
    expect(left).toMatchObject({ rows: 1, userExists: true });
    expect(left.files).toContain(stuck);
    app.storage.delete = original;
    expect(await purgeAt(app, after(31))).toBe(1);
    expect(await whatIsLeft(app, ana, library)).toMatchObject({
      files: [],
      rows: 0,
      userExists: false,
    });
  });

  it("stops between items when asked, and the next run continues", async () => {
    const { app, ana, remove } = await setup(open);
    const library = await fillLibrary(app, ana, "a".repeat(32));
    await remove(ana);
    const original = app.storage.delete.bind(app.storage);
    let deletes = 0;
    app.storage.delete = (key) => {
      deletes += 1;
      return original(key);
    };

    expect(await purgeAt(app, after(31), { shouldStop: () => deletes >= 4 })).toBe(0);

    // Two items were done (three files each) and the third was not started.
    expect(deletes).toBe(6);
    expect((await whatIsLeft(app, ana, library)).userExists).toBe(true);
    expect(await purgeAt(app, after(31))).toBe(1);
    expect(await whatIsLeft(app, ana, library)).toMatchObject({
      files: [],
      rows: 0,
      userExists: false,
    });
  });

  it("removes the person's empty folders before the user row, and only empty ones", async () => {
    const { app, ana, bo, remove } = await setup(open);
    const anas = await fillLibrary(app, ana, "a".repeat(32));
    const bos = await seedMedia(app, bo, { withCache: true });
    await remove(ana);
    const root = app.config.dataDirectory;
    await mkdir(join(root, "library", "ana", "2026", "01"), { recursive: true });
    await writeFile(join(root, "library", "ana", "stray.txt"), "not ours to delete");
    let folderGoneBeforeUser = false;
    const real = createPurgeStore(app.database);
    const store: PurgeStore = {
      ...real,
      deleteUser: async (id) => {
        folderGoneBeforeUser = !(await exists(join(root, "library", "ana", "2026")));
        return real.deleteUser(id);
      },
    };

    await purgeAt(app, after(31), { store });

    expect(folderGoneBeforeUser).toBe(true);
    expect(await exists(join(root, "library", "ana", "stray.txt"))).toBe(true);
    expect(await exists(join(root, "library"))).toBe(true);
    expect(await exists(join(root, "library", "bo"))).toBe(true);
    expect(await exists(dirname(join(root, bos.path)))).toBe(true);
    for (const item of anas.items) expect(await exists(join(root, "cache", item.id))).toBe(false);
    expect(await exists(join(root, "cache", bos.id))).toBe(true);
  });

  it("skips more than a batch of undeletable files and still deletes every other one", async () => {
    const { app, ana, remove } = await setup(open);
    const items = [];
    for (let index = 0; index < 130; index += 1) items.push(await seedMedia(app, ana));
    await remove(ana);
    const stuck = new Set(items.slice(0, 105).map((item) => item.path));
    const original = app.storage.delete.bind(app.storage);
    app.storage.delete = (key) =>
      stuck.has(key)
        ? Promise.reject(Object.assign(new Error("no"), { code: "EIO" }))
        : original(key);
    const rows = createLibraryStore(app.database);

    expect(await purgeAt(app, after(31))).toBe(0);

    const left = (await rows.listTimeline(ana.id, { limit: 500 })).map((row) => row.path);
    expect(left.sort()).toEqual([...stuck].sort());
    app.storage.delete = original;
    expect(await purgeAt(app, after(31))).toBe(1);
    expect(await rows.listTimeline(ana.id, { limit: 500 })).toEqual([]);
  });

  it("stops while removing the folders, keeps the user, and the next run finishes", async () => {
    const { app, ana, remove } = await setup(open);
    const library = await fillLibrary(app, ana, "a".repeat(32));
    await remove(ana);
    const root = app.config.dataDirectory;
    let stopNow = false;
    const original = app.storage.removeEmptyFolder?.bind(app.storage);
    app.storage.removeEmptyFolder = async (key) => {
      await original?.(key);
      // The first library folder is where the run is told to stop.
      if (key.startsWith("library/")) stopNow = true;
    };

    expect(await purgeAt(app, after(31), { shouldStop: () => stopNow })).toBe(0);

    expect((await whatIsLeft(app, ana, library)).userExists).toBe(true);
    app.storage.removeEmptyFolder = original;
    expect(await purgeAt(app, after(31))).toBe(1);
    expect(await whatIsLeft(app, ana, library)).toMatchObject({ files: [], userExists: false });
    expect(await exists(join(root, "library", "ana"))).toBe(false);
    for (const item of library.items)
      expect(await exists(join(root, "cache", item.id))).toBe(false);
  });

  it("removes folders left by an earlier run, and never follows a link out of the person's folder", async () => {
    const { app, ana, remove } = await setup(open);
    await remove(ana);
    const root = app.config.dataDirectory;
    await mkdir(join(root, "library", "ana", "2019", "07"), { recursive: true });
    const outside = await mkdtemp(join(tmpdir(), "fotobunker-outside-"));
    await mkdir(join(outside, "empty"));
    await symlink(outside, join(root, "library", "ana", "link"));

    await purgeAt(app, after(31));

    expect(await exists(join(root, "library", "ana", "2019"))).toBe(false);
    expect(await exists(join(outside, "empty"))).toBe(true);
    expect(await exists(outside)).toBe(true);
    await rm(outside, { recursive: true, force: true });
  });

  it("ends in the same state when two runs overlap", async () => {
    const { app, ana, bo, remove } = await setup(open);
    const anas = await fillLibrary(app, ana, "a".repeat(32));
    const bos = await fillLibrary(app, bo, "b".repeat(32));
    await remove(ana);

    await Promise.all([purgeAt(app, after(31)), purgeAt(app, after(31))]);

    expect(await whatIsLeft(app, ana, anas)).toMatchObject({
      files: [],
      rows: 0,
      userExists: false,
    });
    expect(await whatIsLeft(app, bo, bos)).toMatchObject({ rows: 3, userExists: true });
  });
});

describeOnEachDatabase("restoring a user in detail", (open) => {
  const trashedAt = async (app: FastifyInstance, userId: string, id: string) =>
    (await createLibraryStore(app.database).find(userId, id))?.deletedAt?.getTime();

  it("leaves another user's trash dates alone", async () => {
    const { app, ana, bo, remove, restore } = await setup(open);
    const [first, second] = [await seedMedia(app, ana), await seedMedia(app, bo)];
    const rows = createLibraryStore(app.database);
    await rows.moveToTrash(ana.id, first.id, start);
    await rows.moveToTrash(bo.id, second.id, start);
    vi.setSystemTime(after(10));
    await remove(ana);
    vi.setSystemTime(after(20));

    await restore(ana);

    expect(await trashedAt(app, ana.id, first.id)).toBe(after(10).getTime());
    expect(await trashedAt(app, bo.id, second.id)).toBe(start.getTime());
  });

  it("does not bring back items that were already past their 30 days when the user was removed", async () => {
    const { app, ana, remove, restore } = await setup(open);
    const old = await seedMedia(app, ana);
    await createLibraryStore(app.database).moveToTrash(ana.id, old.id, start);
    vi.setSystemTime(after(35));
    await remove(ana);
    vi.setSystemTime(after(40));

    await restore(ana);

    expect(await trashedAt(app, ana.id, old.id)).toBe(start.getTime());
  });

  it("does not move the trash into the past when the clock was set back", async () => {
    const { app, ana, remove, restore } = await setup(open);
    const item = await seedMedia(app, ana);
    await createLibraryStore(app.database).moveToTrash(ana.id, item.id, start);
    vi.setSystemTime(after(10));
    await remove(ana);
    vi.setSystemTime(after(5));

    expect((await restore(ana)).statusCode).toBe(200);

    expect(await trashedAt(app, ana.id, item.id)).toBe(start.getTime());
  });

  it("deletes the sessions on removal and again on restore", async () => {
    const { app, ana, remove, restore, login } = await setup(open);
    const auth = createAuthStore(app.database);
    const refresh = (await login("ana")).json<{ refreshToken: string }>().refreshToken;
    const sessionId = refresh.split(".")[0] ?? "";
    expect(await auth.findSession(sessionId)).toBeDefined();

    await remove(ana);

    expect(await auth.findSession(sessionId)).toBeUndefined();
    // A sign-in that passed its check just before the removal.
    await auth.insertSession({
      id: "late-session",
      userId: ana.id,
      refreshTokenHash: "late-hash",
      deviceName: "phone",
      expiresAt: after(90),
      lastUsedAt: start,
    });
    await restore(ana);
    expect(await auth.findSession("late-session")).toBeUndefined();
  });

  it("refuses an upload that completes after the removal", async () => {
    const { app, ana, remove } = await setup(open);
    const { readFile } = await import("node:fs/promises");
    const upload = await startPhotoUpload(app, ana.authorization, await readFile(sample));
    const body = new PassThrough();
    const finished = upload.finish(body);
    await new Promise((resolve) => setTimeout(resolve, 100));

    await remove(ana);
    body.end(upload.bytes);

    expect((await finished).statusCode).toBe(403);
    expect(await createLibraryStore(app.database).listTimeline(ana.id, { limit: 10 })).toEqual([]);
    expect(await createUserStore(app.database).findUserById(ana.id)).toBeDefined();
  });
});

describe("the sweep and the jobs", () => {
  it("stops a long run when the server shuts down", async () => {
    const store: PurgeStore = {
      listDue: () => Promise.resolve([{ id: "user", username: "user" }]),
      claim: () => Promise.resolve(true),
      deleteSessions: () => Promise.resolve(),
      // Yields to the event loop, so a missing stop flag makes the test fail on its timer instead of hanging.
      listMedia: () =>
        new Promise((resolve) => {
          setImmediate(() => {
            resolve([{ id: "item", path: "library/user/2026/01/item.bin" }]);
          });
        }),
      deleteMedia: () => Promise.resolve(),
      deleteAlbums: () => Promise.resolve(),
      deleteUser: () => Promise.resolve(true),
    };
    // Partial mock: the sweep only deletes.
    const storage = { delete: () => Promise.resolve() } as unknown as Storage;

    const stop = startPurgeSweep(
      { store, storage, removeUploads: () => Promise.resolve(), onFailed: () => undefined },
      () => undefined,
    );

    await expect(
      Promise.race([
        stop(),
        new Promise((_, reject) => {
          setTimeout(() => {
            reject(new Error("did not stop"));
          }, 3000);
        }),
      ]),
    ).resolves.toBeUndefined();
  });

  it("makes a job for an item that was removed meanwhile take its thumbnails away again", async () => {
    const testApp = await createTestApp();
    opened.push(testApp);
    const { app } = testApp;
    await app.ready();
    const { readFile } = await import("node:fs/promises");
    await app.storage.write("library/ana/photo.jpg", Readable.from([await readFile(sample)]));
    // The item is there when the job starts and gone when it has written its files.
    const answers = [true, false];
    const handlers = createMediaHandlers(app.storage, join(testApp.dataDirectory, "tmp"), () =>
      Promise.resolve(answers.shift() ?? false),
    );
    const job: Job = {
      id: "job",
      type: "photo-derivatives",
      payload: { mediaId: "item", sourceKey: "library/ana/photo.jpg" },
      status: "running",
      attempts: 1,
      runAfter: new Date(),
      error: null,
    };

    await handlers["photo-derivatives"]?.(job, new AbortController().signal);

    expect(await app.storage.stat("cache/item/thumb.webp")).toBeUndefined();
    expect(await app.storage.stat("cache/item/preview.webp")).toBeUndefined();
  });
});
