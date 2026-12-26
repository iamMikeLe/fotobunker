import { randomUUID } from "node:crypto";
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

interface AlbumBody {
  id: string;
  name: string;
  coverMediaId: string | null;
  mediaCount: number;
}
interface Page {
  items: { id: string }[];
  nextCursor: string | null;
}

async function start() {
  testApp = await createTestApp();
  await testApp.app.ready();
  const { app } = testApp;
  const alice = await addUser(app, "alice");
  const bob = await addUser(app, "bob");
  const request = (
    user: { authorization: string },
    method: "GET" | "POST" | "PATCH" | "DELETE",
    url: string,
    payload?: object,
  ) =>
    app.inject({
      method,
      url: `/api/v1${url}`,
      headers: { authorization: user.authorization },
      ...(payload === undefined ? {} : { payload }),
    });
  const createAlbum = async (user: typeof alice, name = "Holiday") =>
    (await request(user, "POST", "/albums", { name })).json<AlbumBody>();
  return { app, alice, bob, request, createAlbum };
}

const unknownId = "0b7a2c1e-6d52-4b57-9a77-0f3f5b1c9d10";

describe("albums", () => {
  it("creates an album, adds own media and lists it back, newest first", async () => {
    const { app, alice, request, createAlbum } = await start();
    const older = await seedMedia(app, alice, { takenAt: new Date("2026-01-01T00:00:00Z") });
    const newer = await seedMedia(app, alice, { takenAt: new Date("2026-01-02T00:00:00Z") });
    const outside = await seedMedia(app, alice);
    const album = await createAlbum(alice);
    expect(album).toMatchObject({ name: "Holiday", coverMediaId: null, mediaCount: 0 });

    const add = await request(alice, "POST", `/albums/${album.id}/media`, {
      mediaIds: [older.id, newer.id],
    });
    expect(add.statusCode).toBe(204);

    const list = (await request(alice, "GET", "/albums")).json<{ albums: AlbumBody[] }>();
    expect(list.albums).toEqual([
      expect.objectContaining({ id: album.id, mediaCount: 2, coverMediaId: newer.id }),
    ]);
    const media = (await request(alice, "GET", `/albums/${album.id}/media`)).json<Page>();
    expect(media.items.map((item) => item.id)).toEqual([newer.id, older.id]);
    expect(media.items.map((item) => item.id)).not.toContain(outside.id);
  });

  it("pages album media with the timeline cursor and rejects a bad cursor", async () => {
    const { app, alice, request, createAlbum } = await start();
    const album = await createAlbum(alice);
    const ids: string[] = [];
    for (let day = 1; day <= 5; day += 1) {
      const { id } = await seedMedia(app, alice, {
        takenAt: new Date(`2026-01-0${String(day)}T00:00:00Z`),
      });
      ids.push(id);
    }
    await request(alice, "POST", `/albums/${album.id}/media`, { mediaIds: ids });
    const first = (await request(alice, "GET", `/albums/${album.id}/media?limit=2`)).json<Page>();
    expect(first.items.map((item) => item.id)).toEqual([ids[4], ids[3]]);
    const cursor = encodeURIComponent(first.nextCursor ?? "");
    const second = (
      await request(alice, "GET", `/albums/${album.id}/media?limit=2&before=${cursor}`)
    ).json<Page>();
    expect(second.items.map((item) => item.id)).toEqual([ids[2], ids[1]]);
    expect(
      (await request(alice, "GET", `/albums/${album.id}/media?before=nonsense`)).statusCode,
    ).toBe(400);
  });

  it("answers 404 for another user's media or an unknown id, and adds nothing", async () => {
    const { app, alice, bob, request, createAlbum } = await start();
    const mine = await seedMedia(app, alice);
    const theirs = await seedMedia(app, bob);
    const album = await createAlbum(alice);
    for (const mediaIds of [[theirs.id], [mine.id, theirs.id], [mine.id, unknownId]]) {
      const response = await request(alice, "POST", `/albums/${album.id}/media`, { mediaIds });
      expect(response.statusCode).toBe(404);
    }
    const after = (await request(alice, "GET", `/albums/${album.id}`)).json<AlbumBody>();
    expect(after.mediaCount).toBe(0);
  });

  it("adds idempotently and removes one item", async () => {
    const { app, alice, request, createAlbum } = await start();
    const item = await seedMedia(app, alice);
    const album = await createAlbum(alice);
    const url = `/albums/${album.id}/media`;
    expect((await request(alice, "POST", url, { mediaIds: [item.id, item.id] })).statusCode).toBe(
      204,
    );
    expect((await request(alice, "POST", url, { mediaIds: [item.id] })).statusCode).toBe(204);
    expect((await request(alice, "GET", `/albums/${album.id}`)).json<AlbumBody>().mediaCount).toBe(
      1,
    );
    const remove = { mediaIds: [item.id] };
    expect((await request(alice, "POST", `${url}/remove`, remove)).statusCode).toBe(204);
    expect((await request(alice, "POST", `${url}/remove`, remove)).statusCode).toBe(204);
    expect((await request(alice, "GET", `/albums/${album.id}`)).json<AlbumBody>()).toMatchObject({
      mediaCount: 0,
      coverMediaId: null,
    });
    expect(
      (await request(alice, "POST", `/albums/${unknownId}/media/remove`, remove)).statusCode,
    ).toBe(404);
  });

  it("removes several items in one request and ignores ids not in the album", async () => {
    const { app, alice, bob, request, createAlbum } = await start();
    const first = await seedMedia(app, alice, { takenAt: new Date("2026-01-01T00:00:00Z") });
    const second = await seedMedia(app, alice, { takenAt: new Date("2026-01-02T00:00:00Z") });
    const kept = await seedMedia(app, alice, { takenAt: new Date("2026-01-03T00:00:00Z") });
    const outside = await seedMedia(app, alice);
    const album = await createAlbum(alice);
    const url = `/albums/${album.id}`;
    await request(alice, "POST", `${url}/media`, { mediaIds: [first.id, second.id, kept.id] });
    await request(alice, "PATCH", url, { coverMediaId: first.id });

    const body = { mediaIds: [first.id, second.id, outside.id, unknownId] };
    expect((await request(alice, "POST", `${url}/media/remove`, body)).statusCode).toBe(204);
    expect((await request(alice, "POST", `${url}/media/remove`, body)).statusCode).toBe(204);
    expect((await request(alice, "GET", url)).json<AlbumBody>()).toMatchObject({
      mediaCount: 1,
      coverMediaId: kept.id,
    });
    // Removed from the album only; still in the library.
    const library = (await request(alice, "GET", "/media")).json<{ items: { id: string }[] }>();
    expect(library.items.map((item) => item.id)).toContain(first.id);

    expect((await request(bob, "POST", `${url}/media/remove`, body)).statusCode).toBe(404);
    const missing = await request(alice, "POST", `/albums/${unknownId}/media/remove`, body);
    expect(missing.statusCode).toBe(404);
  });

  it("refuses an empty list and more than 500 ids when removing", async () => {
    const { alice, request, createAlbum } = await start();
    const album = await createAlbum(alice);
    const send = (mediaIds: string[]) =>
      request(alice, "POST", `/albums/${album.id}/media/remove`, { mediaIds });
    expect((await send([])).statusCode).toBe(400);
    const many = Array.from(
      { length: 501 },
      (_, index) => `0b7a2c1e-6d52-4b57-9a77-${String(index).padStart(12, "0")}`,
    );
    expect((await send(many)).statusCode).toBe(400);
  });

  it("renames, and sets and clears the cover", async () => {
    const { app, alice, request, createAlbum } = await start();
    const older = await seedMedia(app, alice, { takenAt: new Date("2026-01-01T00:00:00Z") });
    const newer = await seedMedia(app, alice, { takenAt: new Date("2026-01-02T00:00:00Z") });
    const outside = await seedMedia(app, alice);
    const album = await createAlbum(alice);
    await request(alice, "POST", `/albums/${album.id}/media`, { mediaIds: [older.id, newer.id] });
    const url = `/albums/${album.id}`;

    const renamed = await request(alice, "PATCH", url, { name: "Summer", coverMediaId: older.id });
    expect(renamed.json<AlbumBody>()).toMatchObject({ name: "Summer", coverMediaId: older.id });
    const rejected = await request(alice, "PATCH", url, { name: "Nope", coverMediaId: outside.id });
    expect(rejected.statusCode).toBe(404);
    expect((await request(alice, "GET", url)).json<AlbumBody>().name).toBe("Summer");
    expect((await request(alice, "PATCH", url, { name: "" })).statusCode).toBe(400);
    expect((await request(alice, "PATCH", url, { name: "x".repeat(101) })).statusCode).toBe(400);

    await request(alice, "POST", `${url}/media/remove`, { mediaIds: [older.id] });
    expect((await request(alice, "GET", url)).json<AlbumBody>().coverMediaId).toBe(newer.id);
    await request(alice, "PATCH", url, { coverMediaId: newer.id });
    const cleared = await request(alice, "PATCH", url, { coverMediaId: null });
    expect(cleared.json<AlbumBody>().coverMediaId).toBe(newer.id);
  });

  it("rejects a name that is only whitespace, on create and rename", async () => {
    const { alice, request, createAlbum } = await start();
    const created = await request(alice, "POST", "/albums", { name: "   " });
    expect(created.statusCode).toBe(400);
    expect(created.json()).toEqual({
      code: "validation_failed",
      message: expect.any(String) as unknown,
    });
    const album = await createAlbum(alice, "  Padded  ");
    expect(album.name).toBe("Padded");
    const renamed = await request(alice, "PATCH", `/albums/${album.id}`, { name: " \t " });
    expect(renamed.statusCode).toBe(400);
    expect((await request(alice, "GET", `/albums/${album.id}`)).json<AlbumBody>().name).toBe(
      "Padded",
    );
  });

  it("limits the batch size", async () => {
    const { alice, request, createAlbum } = await start();
    const album = await createAlbum(alice);
    const mediaIds = Array.from({ length: 501 }, () => randomUUID());
    expect(
      (await request(alice, "POST", `/albums/${album.id}/media`, { mediaIds })).statusCode,
    ).toBe(400);
    expect(
      (await request(alice, "POST", `/albums/${album.id}/media`, { mediaIds: [] })).statusCode,
    ).toBe(400);
  });

  it("hides another user's album everywhere", async () => {
    const { app, alice, bob, request, createAlbum } = await start();
    const item = await seedMedia(app, bob);
    const album = await createAlbum(alice);
    expect((await request(bob, "GET", "/albums")).json<{ albums: unknown[] }>().albums).toEqual([]);
    const url = `/albums/${album.id}`;
    const attempts = [
      request(bob, "GET", url),
      request(bob, "PATCH", url, { name: "Mine now" }),
      request(bob, "DELETE", url),
      request(bob, "GET", `${url}/media`),
      request(bob, "POST", `${url}/media`, { mediaIds: [item.id] }),
      request(bob, "POST", `${url}/media/remove`, { mediaIds: [item.id] }),
    ];
    for (const response of await Promise.all(attempts)) expect(response.statusCode).toBe(404);
    expect((await request(alice, "GET", url)).json<AlbumBody>().name).toBe("Holiday");
  });

  it("deletes an album without deleting its media", async () => {
    const { app, alice, request, createAlbum } = await start();
    const item = await seedMedia(app, alice);
    const album = await createAlbum(alice);
    await request(alice, "POST", `/albums/${album.id}/media`, { mediaIds: [item.id] });
    expect((await request(alice, "DELETE", `/albums/${album.id}`)).statusCode).toBe(204);
    expect((await request(alice, "GET", `/albums/${album.id}`)).statusCode).toBe(404);
    expect((await request(alice, "GET", "/media")).json<Page>().items.map((i) => i.id)).toEqual([
      item.id,
    ]);
  });

  it("hides trashed media, falls back for the cover, and shows it again on restore", async () => {
    const { app, alice, request, createAlbum } = await start();
    const older = await seedMedia(app, alice, { takenAt: new Date("2026-01-01T00:00:00Z") });
    const newer = await seedMedia(app, alice, { takenAt: new Date("2026-01-02T00:00:00Z") });
    const album = await createAlbum(alice);
    const url = `/albums/${album.id}`;
    await request(alice, "POST", `${url}/media`, { mediaIds: [older.id, newer.id] });
    await request(alice, "PATCH", url, { coverMediaId: newer.id });

    await request(alice, "DELETE", `/media/${newer.id}`);
    expect((await request(alice, "GET", url)).json<AlbumBody>()).toMatchObject({
      mediaCount: 1,
      coverMediaId: older.id,
    });
    expect(
      (await request(alice, "GET", `${url}/media`)).json<Page>().items.map((i) => i.id),
    ).toEqual([older.id]);

    await request(alice, "POST", `/media/${newer.id}/restore`);
    expect((await request(alice, "GET", url)).json<AlbumBody>()).toMatchObject({
      mediaCount: 2,
      coverMediaId: newer.id,
    });
  });

  it("drops the membership when the trash sweep purges the media", async () => {
    const { app, alice, request, createAlbum } = await start();
    const gone = await seedMedia(app, alice);
    const kept = await seedMedia(app, alice);
    const album = await createAlbum(alice);
    const url = `/albums/${album.id}`;
    await request(alice, "POST", `${url}/media`, { mediaIds: [gone.id, kept.id] });
    await request(alice, "PATCH", url, { coverMediaId: gone.id });
    const library = createLibraryStore(app.database);
    const deletedAt = new Date("2026-01-01T00:00:00Z");
    await library.moveToTrash(alice.id, gone.id, deletedAt);
    const later = new Date(deletedAt.getTime() + trashRetentionMs + 1);
    expect(await purgeExpiredMedia({ library, storage: app.storage, now: later })).toBe(1);
    expect((await request(alice, "GET", url)).json<AlbumBody>()).toMatchObject({
      mediaCount: 1,
      coverMediaId: kept.id,
    });
  });

  it("needs a signed-in user", async () => {
    const { app } = await start();
    expect((await app.inject({ method: "GET", url: "/api/v1/albums" })).statusCode).toBe(401);
  });
});
