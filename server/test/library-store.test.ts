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
import { createMediaStore } from "../src/media/store.js";
import { createUserStore } from "../src/users/store.js";

const postgresUrl = process.env["TEST_POSTGRES_URL"];
const now = new Date("2026-02-01T00:00:00Z");
const day = 24 * 60 * 60 * 1000;

/** The timeline, trash and usage queries must behave the same on every dialect. */
function describeStore(
  name: string,
  open: () => Promise<{ database: Database; cleanup: () => Promise<void> }>,
) {
  describe(name, () => {
    let database: Database;
    let cleanup: () => Promise<void>;
    let store: LibraryStore;
    let userId: string;

    beforeEach(async () => {
      ({ database, cleanup } = await open());
      await migrateDatabase(database);
      store = createLibraryStore(database);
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

    async function add(overrides: Partial<NewMedia> = {}, owner = userId) {
      const id = overrides.id ?? randomUUID();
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
        takenAt: now,
        mime: "image/jpeg",
        createdAt: now,
        ...overrides,
      });
      return id;
    }

    it("pages through equal capture times without overlap or gap", async () => {
      const sameTime = new Date("2026-01-10T10:00:00Z");
      const ids = [
        ...(await Promise.all(Array.from({ length: 5 }, () => add({ takenAt: sameTime })))),
        await add({ takenAt: new Date("2026-01-11T10:00:00Z") }),
        await add({ takenAt: new Date("2026-01-09T10:00:00Z") }),
      ];
      await add({ takenAt: sameTime }, await addUser());

      const seen: string[] = [];
      let before: { time: Date; id: string } | undefined;
      for (let page = 0; page < 10; page += 1) {
        const rows = await store.listTimeline(userId, { before, limit: 2 });
        seen.push(...rows.map((row) => row.id));
        const last = rows.at(-1);
        if (rows.length < 2 || !last) break;
        before = { time: last.takenAt, id: last.id };
      }
      expect(new Set(seen).size).toBe(7);
      expect([...seen].sort()).toEqual([...ids].sort());
      expect(seen[0]).toBe(ids[5]);
      expect(seen[6]).toBe(ids[6]);
    });

    it("moves an item to the trash and back, for its owner only", async () => {
      const id = await add();
      expect(await store.moveToTrash(await addUser(), id, now)).toBe(false);
      expect(await store.moveToTrash(userId, id, now)).toBe(true);
      expect(await store.listTimeline(userId, { limit: 10 })).toEqual([]);
      const trashed = await store.listTrash(userId, { limit: 10, retainedSince: new Date(0) });
      expect(trashed.map((row) => row.id)).toEqual([id]);
      expect(trashed[0]?.deletedAt).toEqual(now);

      expect(await store.restore(await addUser(), id, new Date(0))).toBeUndefined();
      expect((await store.restore(userId, id, new Date(0)))?.deletedAt).toBeNull();
      expect((await store.listTimeline(userId, { limit: 10 })).map((row) => row.id)).toEqual([id]);
    });

    it("moves many items to the trash at once, skipping other users' and trashed ones", async () => {
      const first = await add();
      const second = await add();
      const already = await add();
      const foreign = await add({}, await addUser());
      await store.moveToTrash(userId, already, now);
      const later = new Date(now.getTime() + day);

      await store.moveManyToTrash(userId, [first, second, already, foreign, randomUUID()], later);

      expect((await store.find(userId, first))?.deletedAt).toEqual(later);
      expect((await store.find(userId, second))?.deletedAt).toEqual(later);
      expect((await store.find(userId, already))?.deletedAt).toEqual(now);
      expect(await store.find(userId, foreign)).toBeUndefined();
      expect(await store.listTimeline(userId, { limit: 10 })).toEqual([]);
    });

    it("does nothing for an empty list", async () => {
      const id = await add();
      await store.moveManyToTrash(userId, [], now);
      expect((await store.find(userId, id))?.deletedAt).toBeNull();
    });

    it("keeps the first deletion time when an item is deleted twice", async () => {
      const id = await add();
      await store.moveToTrash(userId, id, now);
      expect(await store.moveToTrash(userId, id, new Date(now.getTime() + day))).toBe(true);
      expect((await store.find(userId, id))?.deletedAt).toEqual(now);
    });

    it("lists the trash by deletion time, newest first, with a stable cursor", async () => {
      const first = await add();
      const second = await add();
      const third = await add();
      await store.moveToTrash(userId, first, new Date(now.getTime() + 1000));
      await store.moveToTrash(userId, second, new Date(now.getTime() + 3000));
      await store.moveToTrash(userId, third, new Date(now.getTime() + 2000));
      const page = await store.listTrash(userId, { limit: 2, retainedSince: new Date(0) });
      expect(page.map((row) => row.id)).toEqual([second, third]);
      const last = page[1];
      const rest = await store.listTrash(userId, {
        before: last?.deletedAt ? { time: last.deletedAt, id: last.id } : undefined,
        limit: 2,
        retainedSince: new Date(0),
      });
      expect(rest.map((row) => row.id)).toEqual([first]);
    });

    it("refuses to restore, and stops listing, what is past the retention time", async () => {
      const old = await add();
      const recent = await add();
      await store.moveToTrash(userId, old, new Date(now.getTime() - 31 * day));
      await store.moveToTrash(userId, recent, new Date(now.getTime() - day));
      const retainedSince = new Date(now.getTime() - 30 * day);
      expect(await store.restore(userId, old, retainedSince)).toBeUndefined();
      expect(
        (await store.listTrash(userId, { limit: 10, retainedSince })).map((row) => row.id),
      ).toEqual([recent]);
      const expired = await store.listExpired(retainedSince, 10);
      expect(expired).toEqual([expect.objectContaining({ id: old, userId })]);
      await store.purge(old, retainedSince);
      expect(await store.find(userId, old)).toBeUndefined();
      expect(await store.listExpired(retainedSince, 10)).toEqual([]);
    });

    it("never purges an item that is not in the trash", async () => {
      const id = await add();
      await store.purge(id, now);
      expect(await store.find(userId, id)).toBeDefined();
    });

    it("never purges an item that was deleted after the cutoff", async () => {
      const recent = await add();
      await store.moveToTrash(userId, recent, new Date(now.getTime() - day));
      await store.purge(recent, new Date(now.getTime() - 30 * day));
      expect(await store.find(userId, recent)).toBeDefined();
    });

    it("sums the used and saved bytes, trash included", async () => {
      expect(await store.usageOf(userId)).toBeUndefined();
      await add({ bytes: 100, originalBytes: 300 });
      const trashed = await add({ bytes: 50, originalBytes: 80 });
      await add({ bytes: 70, originalBytes: 70 });
      await add({ bytes: 10, originalBytes: null });
      await store.moveToTrash(userId, trashed, now);
      expect(await store.usageOf(userId)).toEqual({ usedBytes: 230, savedBytes: 230 });
    });
  });
}

describeStore("SQLite", async () => {
  const directory = await mkdtemp(join(tmpdir(), "fotobunker-library-store-"));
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
  console.warn("TEST_POSTGRES_URL is not set: skipping the Postgres library store tests");
}
