import { randomUUID } from "node:crypto";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import pg from "pg";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { createAlbumStore, type AlbumStore } from "../src/albums/store.js";
import { openDatabase, type Database } from "../src/database/connection.js";
import { migrateDatabase } from "../src/database/migrate.js";
import { createLibraryStore, type LibraryStore } from "../src/media/library-store.js";
import { createMediaStore } from "../src/media/store.js";
import { createUserStore } from "../src/users/store.js";

const postgresUrl = process.env["TEST_POSTGRES_URL"];
const now = new Date("2026-02-01T00:00:00Z");

/** Album queries must behave the same on every dialect, including what a purged media row takes with it. */
function describeStore(
  name: string,
  open: () => Promise<{ database: Database; cleanup: () => Promise<void> }>,
) {
  describe(name, () => {
    let database: Database;
    let cleanup: () => Promise<void>;
    let store: AlbumStore;
    let library: LibraryStore;
    let userId: string;

    beforeEach(async () => {
      ({ database, cleanup } = await open());
      await migrateDatabase(database);
      store = createAlbumStore(database);
      library = createLibraryStore(database);
      userId = await addUser();
    });

    afterEach(async () => {
      await database.close();
      await cleanup();
    });

    async function addUser() {
      const id = randomUUID();
      await createUserStore(database).insertUser({
        id,
        username: `user-${id}`,
        passwordHash: "x",
        role: "user",
        createdAt: now,
        disabledAt: null,
      });
      return id;
    }

    async function addMedia(owner = userId, takenAt = now) {
      const id = randomUUID();
      await createMediaStore(database).insertWithinQuota({
        id,
        userId: owner,
        kind: "photo",
        path: `library/u/2026/01/${id}.jpg`,
        sha256: id.replaceAll("-", "").padEnd(64, "0"),
        bytes: 100,
        originalBytes: 300,
        width: 1,
        height: 1,
        takenAt,
        mime: "image/jpeg",
        createdAt: now,
      });
      return id;
    }

    async function addAlbum(owner = userId) {
      const id = randomUUID();
      await store.create({ id, userId: owner, name: "Trip", createdAt: now });
      return id;
    }

    it("counts only visible media and falls back to the newest as cover", async () => {
      const albumId = await addAlbum();
      const older = await addMedia(userId, new Date("2026-01-01T00:00:00Z"));
      const newer = await addMedia(userId, new Date("2026-01-02T00:00:00Z"));
      expect(await store.addMedia(userId, albumId, [older, newer, newer], now)).toBe("ok");
      expect(await store.find(userId, albumId)).toMatchObject({
        mediaCount: 2,
        coverMediaId: newer,
      });
      await library.moveToTrash(userId, newer, now);
      expect(await store.find(userId, albumId)).toMatchObject({
        mediaCount: 1,
        coverMediaId: older,
      });
      expect((await store.list(userId)).map((album) => album.mediaCount)).toEqual([1]);
    });

    it("adds nothing when one item is not the user's", async () => {
      const albumId = await addAlbum();
      const mine = await addMedia();
      const theirs = await addMedia(await addUser());
      expect(await store.addMedia(userId, albumId, [mine, theirs], now)).toBe("no_media");
      expect(await store.find(userId, albumId)).toMatchObject({ mediaCount: 0 });
      expect(await store.addMedia(await addUser(), albumId, [mine], now)).toBe("no_album");
    });

    it("keeps the media when the album goes, and the album when the media is purged", async () => {
      const albumId = await addAlbum();
      const item = await addMedia();
      const other = await addMedia();
      await store.addMedia(userId, albumId, [item, other], now);
      await store.update(userId, albumId, { coverMediaId: item });
      await library.moveToTrash(userId, item, now);
      await library.purge(item, now);
      expect(await store.find(userId, albumId)).toMatchObject({
        mediaCount: 1,
        coverMediaId: other,
      });
      expect(await store.delete(userId, albumId)).toBe(true);
      expect(await library.find(userId, other)).toBeDefined();
      expect(await store.delete(userId, albumId)).toBe(false);
    });

    it("removes many items, clears the cover and ignores ids not in the album", async () => {
      const albumId = await addAlbum();
      const first = await addMedia();
      const second = await addMedia();
      const kept = await addMedia();
      const outside = await addMedia();
      await store.addMedia(userId, albumId, [first, second, kept], now);
      await store.update(userId, albumId, { coverMediaId: first });
      const ids = [first, second, outside, randomUUID()];
      expect(await store.removeManyMedia(userId, albumId, ids)).toBe(true);
      expect(await store.removeManyMedia(userId, albumId, ids)).toBe(true);
      expect(await store.find(userId, albumId)).toMatchObject({
        mediaCount: 1,
        coverMediaId: kept,
      });
      expect(await library.find(userId, first)).toBeDefined();
      expect(await store.removeManyMedia(await addUser(), albumId, [kept])).toBe(false);
      expect(await store.find(userId, albumId)).toMatchObject({ mediaCount: 1 });
    });

    it("refuses a cover that is not in the album", async () => {
      const albumId = await addAlbum();
      const outside = await addMedia();
      expect(await store.update(userId, albumId, { name: "New", coverMediaId: outside })).toBe(
        "not_in_album",
      );
      expect(await store.find(userId, albumId)).toMatchObject({ name: "Trip" });
    });
  });
}

describeStore("SQLite", async () => {
  const directory = await mkdtemp(join(tmpdir(), "fotobunker-album-store-"));
  return {
    database: openDatabase(join(directory, "fotobunker.db")),
    cleanup: () => rm(directory, { recursive: true, force: true }),
  };
});

if (postgresUrl) {
  describeStore("Postgres", async () => {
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
  console.warn("TEST_POSTGRES_URL is not set: skipping the Postgres album store tests");
}
