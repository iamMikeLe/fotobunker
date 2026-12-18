import { randomUUID } from "node:crypto";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import pg from "pg";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { openDatabase, type Database } from "../src/database/connection.js";
import { migrateDatabase } from "../src/database/migrate.js";
import type { NewMedia } from "../src/database/types.js";
import { createLibraryStore, type LibraryStore } from "../src/media/library-store.js";
import { createMediaStore, type MediaStore } from "../src/media/store.js";
import { trashRetentionMs } from "../src/media/trash.js";
import { createUserStore } from "../src/users/store.js";

const postgresUrl = process.env["TEST_POSTGRES_URL"];
const now = new Date("2026-01-01T00:00:00Z");

/** The upload queries must behave the same on every dialect. */
function describeStore(
  name: string,
  open: () => Promise<{ database: Database; cleanup: () => Promise<void> }>,
) {
  describe(name, () => {
    let database: Database;
    let cleanup: () => Promise<void>;
    let store: MediaStore;
    let library: LibraryStore;
    let userId: string;

    beforeEach(async () => {
      ({ database, cleanup } = await open());
      await migrateDatabase(database);
      store = createMediaStore(database);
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

    async function setQuota(quotaBytes: number) {
      await createUserStore(database).applyUserChange(
        userId,
        { quotaBytes },
        { revokeSessions: false, now },
      );
    }

    function row(overrides: Partial<NewMedia> = {}): NewMedia {
      const id = randomUUID();
      return {
        id,
        userId,
        kind: "photo",
        path: `library/u/2026/01/${id}.jpg`,
        sha256: id.replaceAll("-", "").padEnd(64, "0"),
        bytes: 100,
        originalBytes: 300,
        width: 1,
        height: 1,
        takenAt: now,
        mime: "image/jpeg",
        createdAt: now,
        ...overrides,
      };
    }

    it("saves a row, finds it by checksum and counts its bytes", async () => {
      const first = row();
      expect(await store.insertWithinQuota(first)).toEqual({ status: "created" });
      expect(await store.findIdByHash(userId, first.sha256)).toBe(first.id);
      expect(await store.findIdByHash(await addUser(), first.sha256)).toBeUndefined();
      expect(await store.usedBytes(userId)).toBe(100);
    });

    it("finds an item by the checksum of its original file", async () => {
      const first = row({ originalSha256: "c".repeat(64) });
      await store.insertWithinQuota(first);
      expect(await store.findIdByHash(userId, "c".repeat(64))).toBe(first.id);
      expect(await store.findIdByHash(await addUser(), "c".repeat(64))).toBeUndefined();
    });

    it("sees a re-encoded copy of a file that was saved unchanged as a duplicate", async () => {
      const first = row();
      await store.insertWithinQuota(first);
      const copy = row({ originalSha256: first.sha256 });
      expect(await store.insertWithinQuota(copy)).toEqual({
        status: "duplicate",
        mediaId: first.id,
      });
    });

    it("sees the same original behind two different encodings as a duplicate", async () => {
      const first = row({ originalSha256: "d".repeat(64) });
      await store.insertWithinQuota(first);
      const again = row({ originalSha256: "d".repeat(64) });
      expect(await store.insertWithinQuota(again)).toEqual({
        status: "duplicate",
        mediaId: first.id,
      });
      expect(await store.usedBytes(userId)).toBe(100);
    });

    describe("with an item in the trash", () => {
      const thirtyOneDays = trashRetentionMs + 24 * 60 * 60 * 1000;

      it("is not found by the duplicate check, by either checksum", async () => {
        const first = row({ originalSha256: "e".repeat(64) });
        await store.insertWithinQuota(first);
        await library.moveToTrash(userId, first.id, new Date());
        expect(await store.findIdByHash(userId, first.sha256)).toBeUndefined();
        expect(await store.findIdByHash(userId, "e".repeat(64))).toBeUndefined();
      });

      it.each([
        ["its checksum", (first: NewMedia) => row({ sha256: first.sha256 })],
        [
          "the checksum of its original",
          (first: NewMedia) => row({ originalSha256: first.originalSha256 }),
        ],
      ])(
        "restores it, without saving a second row, when the same file comes with %s",
        async (_n, again) => {
          const first = row({ originalSha256: "f".repeat(64) });
          await store.insertWithinQuota(first);
          await library.moveToTrash(userId, first.id, new Date());

          expect(await store.insertWithinQuota(again(first))).toEqual({
            status: "duplicate",
            mediaId: first.id,
          });

          const timeline = await library.listTimeline(userId, { limit: 10 });
          expect(timeline.map((item) => item.id)).toEqual([first.id]);
          expect(await store.usedBytes(userId)).toBe(100);
        },
      );

      it("reports one that is past the retention time, with its path, and stores nothing", async () => {
        const first = row();
        await store.insertWithinQuota(first);
        await library.moveToTrash(userId, first.id, new Date(Date.now() - thirtyOneDays));

        expect(await store.insertWithinQuota(row({ sha256: first.sha256 }))).toEqual({
          status: "trash_expired",
          item: { id: first.id, path: first.path },
        });
        expect(await library.listTimeline(userId, { limit: 10 })).toEqual([]);
        expect(await store.usedBytes(userId)).toBe(100);
      });
    });

    it("answers with the existing item for the same user and checksum", async () => {
      const first = row();
      await store.insertWithinQuota(first);
      const again = await store.insertWithinQuota(row({ sha256: first.sha256 }));
      expect(again).toEqual({ status: "duplicate", mediaId: first.id });
      expect(await store.usedBytes(userId)).toBe(100);
      const other = await addUser();
      expect(await store.insertWithinQuota(row({ userId: other, sha256: first.sha256 }))).toEqual({
        status: "created",
      });
    });

    it("allows a row that ends exactly at the quota and refuses one more byte", async () => {
      await setQuota(100);
      expect(await store.insertWithinQuota(row({ bytes: 60 }))).toEqual({ status: "created" });
      expect(await store.insertWithinQuota(row({ bytes: 41 }))).toEqual({
        status: "quota_exceeded",
      });
      expect(await store.insertWithinQuota(row({ bytes: 40 }))).toEqual({ status: "created" });
      expect(await store.usedBytes(userId)).toBe(100);
    });

    it("lets only what fits in the quota through when uploads finish together", async () => {
      await setQuota(100);
      const results = await Promise.all(
        Array.from({ length: 5 }, () => store.insertWithinQuota(row({ bytes: 40 }))),
      );
      expect(results.filter((result) => result.status === "created")).toHaveLength(2);
      expect(await store.usedBytes(userId)).toBe(80);
    });

    it("keeps one row when the same file finishes twice at once", async () => {
      const sha256 = "b".repeat(64);
      const results = await Promise.all([
        store.insertWithinQuota(row({ sha256 })),
        store.insertWithinQuota(row({ sha256 })),
      ]);
      expect(results.map((result) => result.status).sort()).toEqual(["created", "duplicate"]);
      expect(await store.usedBytes(userId)).toBe(100);
    });

    it("removes a row", async () => {
      const first = row();
      await store.insertWithinQuota(first);
      await store.remove(first.id);
      expect(await store.findIdByHash(userId, first.sha256)).toBeUndefined();
    });
  });
}

describeStore("SQLite", async () => {
  const directory = await mkdtemp(join(tmpdir(), "fotobunker-media-store-"));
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
  console.warn("TEST_POSTGRES_URL is not set: skipping the Postgres media store tests");
}
