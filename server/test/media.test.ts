import { afterEach, describe, expect, it } from "vitest";
import { createLibraryStore } from "../src/media/library-store.js";
import { purgeExpiredMedia, trashRetentionMs } from "../src/media/trash.js";
import { createTestApp, type TestApp } from "./helpers/app.js";
import { addUser, seedMedia } from "./helpers/library.js";

let testApp: TestApp | undefined;

afterEach(async () => {
  await testApp?.close();
  testApp = undefined;
});

async function start() {
  testApp = await createTestApp();
  await testApp.app.ready();
  const { app } = testApp;
  const alice = await addUser(app, "alice");
  const bob = await addUser(app, "bob");
  const request = (
    user: { authorization: string },
    method: "GET" | "DELETE" | "POST",
    url: string,
    payload?: object,
  ) =>
    app.inject({
      method,
      url: `/api/v1${url}`,
      headers: { authorization: user.authorization },
      ...(payload === undefined ? {} : { payload }),
    });
  return { app, dataDirectory: testApp.dataDirectory, alice, bob, request };
}

interface MediaItem {
  id: string;
  deletedAt: string | null;
}

interface Page {
  items: MediaItem[];
  nextCursor: string | null;
}

describe("the timeline", () => {
  it("pages newest first through equal capture times with no overlap and no gap", async () => {
    const { app, alice, bob, request } = await start();
    const sameTime = new Date("2026-01-10T10:00:00Z");
    const ids: string[] = [];
    for (let index = 0; index < 5; index += 1) {
      ids.push((await seedMedia(app, alice, { takenAt: sameTime })).id);
    }
    const newest = (await seedMedia(app, alice, { takenAt: new Date("2026-01-11T00:00:00Z") })).id;
    const oldest = (await seedMedia(app, alice, { takenAt: new Date("2026-01-09T00:00:00Z") })).id;
    await seedMedia(app, bob, { takenAt: sameTime });

    const seen: string[] = [];
    let url = "/media?limit=2";
    for (let pages = 0; pages < 10; pages += 1) {
      const page = (await request(alice, "GET", url)).json<Page>();
      seen.push(...page.items.map((item) => item.id));
      if (page.nextCursor === null) break;
      url = `/media?limit=2&before=${encodeURIComponent(page.nextCursor)}`;
    }
    expect(seen).toHaveLength(7);
    expect(new Set(seen).size).toBe(7);
    expect(seen[0]).toBe(newest);
    expect(seen[6]).toBe(oldest);
    expect([...seen].sort()).toEqual([newest, oldest, ...ids].sort());
  });

  it("answers an empty page, and 400 for a cursor that is not one of ours", async () => {
    const { alice, request } = await start();
    expect((await request(alice, "GET", "/media")).json()).toEqual({ items: [], nextCursor: null });
    const bad = await request(alice, "GET", "/media?before=nonsense");
    expect(bad.statusCode).toBe(400);
    expect(bad.json<{ code: string }>().code).toBe("bad_request");
    expect((await request(alice, "GET", "/media?limit=500")).statusCode).toBe(400);
  });

  it("needs a signed-in user", async () => {
    const { app } = await start();
    expect((await app.inject({ method: "GET", url: "/api/v1/media" })).statusCode).toBe(401);
  });
});

describe("the trash", () => {
  it("takes a deleted item off the timeline, lists it, and brings it back on restore", async () => {
    const { app, alice, request } = await start();
    const { id } = await seedMedia(app, alice);

    expect((await request(alice, "DELETE", `/media/${id}`)).statusCode).toBe(204);
    expect((await request(alice, "GET", "/media")).json<Page>().items).toEqual([]);
    const trash = (await request(alice, "GET", "/media/trash")).json<Page>();
    expect(trash.items.map((item) => item.id)).toEqual([id]);
    expect(trash.items[0]?.deletedAt).not.toBeNull();

    const restored = await request(alice, "POST", `/media/${id}/restore`);
    expect(restored.statusCode).toBe(200);
    expect(restored.json<MediaItem>().deletedAt).toBeNull();
    expect((await request(alice, "GET", "/media")).json<Page>().items.map((i) => i.id)).toEqual([
      id,
    ]);
    expect((await request(alice, "GET", "/media/trash")).json<Page>().items).toEqual([]);
  });

  it("moves a selection to the trash in one request, and a repeat is harmless", async () => {
    const { app, alice, request } = await start();
    const first = await seedMedia(app, alice);
    const second = await seedMedia(app, alice, { content: Buffer.from("0123456789ab") });
    const kept = await seedMedia(app, alice, { content: Buffer.from("abcdefghijkl") });
    const body = { mediaIds: [first.id, second.id] };
    const storage = async () =>
      (await request(alice, "GET", "/me/storage")).json<{ usedBytes: number }>();
    const before = await storage();

    expect((await request(alice, "POST", "/media/trash", body)).statusCode).toBe(204);
    expect((await request(alice, "POST", "/media/trash", body)).statusCode).toBe(204);
    expect((await request(alice, "GET", "/media")).json<Page>().items.map((i) => i.id)).toEqual([
      kept.id,
    ]);
    const trash = (await request(alice, "GET", "/media/trash")).json<Page>();
    expect(trash.items.map((item) => item.id).sort()).toEqual([first.id, second.id].sort());
    // The trash still counts until it is emptied.
    expect(await storage()).toEqual(before);
  });

  it("refuses an empty list and more than 500 ids", async () => {
    const { alice, request } = await start();
    const send = (mediaIds: string[]) => request(alice, "POST", "/media/trash", { mediaIds });
    expect((await send([])).statusCode).toBe(400);
    const many = Array.from(
      { length: 501 },
      (_, index) => `0b7a2c1e-6d52-4b57-9a77-${String(index).padStart(12, "0")}`,
    );
    expect((await send(many)).statusCode).toBe(400);
    expect((await send(many.slice(0, 500))).statusCode).toBe(204);
  });

  it("answers 404 for another user's item and for an unknown id, and repeats a delete", async () => {
    const { app, alice, bob, request } = await start();
    const { id } = await seedMedia(app, alice);
    const unknown = "0b7a2c1e-6d52-4b57-9a77-0f3f5b1c9d10";
    expect((await request(bob, "DELETE", `/media/${id}`)).statusCode).toBe(404);
    expect((await request(bob, "POST", `/media/${id}/restore`)).statusCode).toBe(404);
    expect((await request(alice, "DELETE", `/media/${unknown}`)).statusCode).toBe(404);
    expect((await request(alice, "GET", "/media")).json<Page>().items).toHaveLength(1);
    expect((await request(alice, "DELETE", `/media/${id}`)).statusCode).toBe(204);
    expect((await request(alice, "DELETE", `/media/${id}`)).statusCode).toBe(204);
  });

  it("removes files, cache and row 30 days after deletion, and only then", async () => {
    const { app, alice, request } = await start();
    const kept = await seedMedia(app, alice, { withCache: true });
    const gone = await seedMedia(app, alice, {
      withCache: true,
      content: Buffer.from("0123456789ab"),
    });
    const library = createLibraryStore(app.database);
    const deletedAt = new Date("2026-01-01T00:00:00Z");
    await library.moveToTrash(alice.id, gone.id, deletedAt);
    await library.moveToTrash(alice.id, kept.id, new Date(deletedAt.getTime() + 5 * 86_400_000));
    const usedBefore = (await request(alice, "GET", "/me/storage")).json<{ usedBytes: number }>();
    expect(usedBefore.usedBytes).toBe(22);

    const justBefore = new Date(deletedAt.getTime() + trashRetentionMs - 1);
    expect(await purgeExpiredMedia({ library, storage: app.storage, now: justBefore })).toBe(0);
    expect(await app.storage.stat(gone.path)).toBeDefined();

    const later = new Date(deletedAt.getTime() + trashRetentionMs + 1);
    expect(await purgeExpiredMedia({ library, storage: app.storage, now: later })).toBe(1);
    expect(await app.storage.stat(gone.path)).toBeUndefined();
    expect(await app.storage.stat(`cache/${gone.id}/thumb.webp`)).toBeUndefined();
    expect(await app.storage.stat(`cache/${gone.id}/preview.webp`)).toBeUndefined();
    expect(await library.find(alice.id, gone.id)).toBeUndefined();
    expect(await app.storage.stat(kept.path)).toBeDefined();
    expect(await app.storage.stat(`cache/${kept.id}/thumb.webp`)).toBeDefined();
    expect(
      (await request(alice, "GET", "/me/storage")).json<{ usedBytes: number }>().usedBytes,
    ).toBe(10);
  });

  it("keeps going past an item whose files cannot be deleted", async () => {
    const { app, alice } = await start();
    const stuck = await seedMedia(app, alice);
    const fine = await seedMedia(app, alice);
    const library = createLibraryStore(app.database);
    const deletedAt = new Date("2026-01-01T00:00:00Z");
    await library.moveToTrash(alice.id, stuck.id, deletedAt);
    await library.moveToTrash(alice.id, fine.id, new Date(deletedAt.getTime() + 1000));
    const storage = {
      ...app.storage,
      delete: (key: string) =>
        key === stuck.path ? Promise.reject(new Error("disk error")) : app.storage.delete(key),
    };
    const later = new Date(deletedAt.getTime() + trashRetentionMs + 5000);
    const failed: { id: string; error: unknown }[] = [];
    const onItemFailed = (item: { id: string }, error: unknown) => failed.push({ ...item, error });
    expect(await purgeExpiredMedia({ library, storage, now: later, onItemFailed })).toBe(1);
    expect(failed).toMatchObject([{ id: stuck.id, error: { message: "disk error" } }]);
    expect(await library.find(alice.id, fine.id)).toBeUndefined();
    expect(await library.find(alice.id, stuck.id)).toBeDefined();
    expect(await purgeExpiredMedia({ library, storage: app.storage, now: later })).toBe(1);
    expect(await library.find(alice.id, stuck.id)).toBeUndefined();
  });

  it("cannot restore an item past its 30 days, even before the job has run", async () => {
    const { app, alice, request } = await start();
    const { id } = await seedMedia(app, alice);
    await createLibraryStore(app.database).moveToTrash(
      alice.id,
      id,
      new Date(Date.now() - trashRetentionMs - 60_000),
    );
    expect((await request(alice, "POST", `/media/${id}/restore`)).statusCode).toBe(404);
    expect((await request(alice, "GET", "/media/trash")).json<Page>().items).toEqual([]);
  });
});

describe("GET /me/storage", () => {
  it("reports used and saved bytes and the quota", async () => {
    const { app, alice, request } = await start();
    expect((await request(alice, "GET", "/me/storage")).json()).toEqual({
      usedBytes: 0,
      savedBytes: 0,
      quotaBytes: null,
    });
    await seedMedia(app, alice, { content: Buffer.from("0123456789"), originalBytes: 40 });
    expect((await request(alice, "GET", "/me/storage")).json()).toEqual({
      usedBytes: 10,
      savedBytes: 30,
      quotaBytes: null,
    });
  });
});
