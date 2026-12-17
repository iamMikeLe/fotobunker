import { randomUUID } from "node:crypto";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import pg from "pg";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { createAuthStore } from "../src/auth/store.js";
import { openDatabase, type Database } from "../src/database/connection.js";
import { migrateDatabase } from "../src/database/migrate.js";
import * as postgresSchema from "../src/database/schema.postgres.js";
import * as sqliteSchema from "../src/database/schema.sqlite.js";
import { createUserStore, type UserStore } from "../src/users/store.js";

const postgresUrl = process.env["TEST_POSTGRES_URL"];
const now = new Date("2026-01-01T00:00:00Z");

/** The admin queries must behave the same on every dialect. */
function describeStore(
  name: string,
  open: () => Promise<{ database: Database; cleanup: () => Promise<void> }>,
) {
  describe(name, () => {
    let database: Database;
    let cleanup: () => Promise<void>;
    let store: UserStore;

    beforeEach(async () => {
      ({ database, cleanup } = await open());
      await migrateDatabase(database);
      store = createUserStore(database);
    });

    afterEach(async () => {
      await database.close();
      await cleanup();
    });

    async function addUser(role: "admin" | "user", disabledAt: Date | null = null) {
      const id = randomUUID();
      await store.insertUser({
        id,
        username: `user-${id}`,
        passwordHash: "x",
        role,
        createdAt: now,
        disabledAt,
      });
      return id;
    }

    async function addMedia(userId: string, bytes: number, originalBytes: number | null) {
      const row = {
        id: randomUUID(),
        userId,
        kind: "photo" as const,
        path: `${userId}/${randomUUID()}.jpg`,
        sha256: randomUUID().replaceAll("-", "").padEnd(64, "0"),
        bytes,
        originalBytes,
        width: 1,
        height: 1,
        takenAt: now,
        mime: "image/jpeg",
        createdAt: now,
      };
      if (database.dialect === "sqlite") database.db.insert(sqliteSchema.media).values(row).run();
      else await database.db.insert(postgresSchema.media).values(row);
    }

    it("lists, finds and updates users", async () => {
      const id = await addUser("user");
      const keep = { revokeSessions: false, keepAnAdmin: false };
      expect(await store.listUsers()).toHaveLength(1);
      expect((await store.findUserById(id))?.role).toBe("user");
      await store.applyUserChange(
        id,
        { role: "admin", quotaBytes: 5_000_000_000, disabledAt: now },
        keep,
      );
      expect(await store.findUserById(id)).toMatchObject({
        role: "admin",
        quotaBytes: 5_000_000_000,
        disabledAt: now,
      });
      await store.applyUserChange(id, { quotaBytes: null, disabledAt: null }, keep);
      expect(await store.findUserById(id)).toMatchObject({ quotaBytes: null, disabledAt: null });
      expect(await store.applyUserChange(randomUUID(), {}, keep)).toBe("missing");
    });

    it("refuses to disable or demote the only active admin", async () => {
      const only = await addUser("admin");
      await addUser("admin", now);
      const guard = { revokeSessions: false, keepAnAdmin: true };
      expect(await store.applyUserChange(only, { disabledAt: now }, guard)).toBe("last_admin");
      expect(await store.applyUserChange(only, { role: "user" }, guard)).toBe("last_admin");
      expect(await store.findUserById(only)).toMatchObject({ role: "admin", disabledAt: null });
    });

    it("lets only one of two simultaneous changes remove an admin", async () => {
      const first = await addUser("admin");
      const second = await addUser("admin");
      const guard = { revokeSessions: false, keepAnAdmin: true };
      const results = await Promise.all([
        store.applyUserChange(first, { disabledAt: now }, guard),
        store.applyUserChange(second, { role: "user" }, guard),
      ]);
      expect([...results].sort()).toEqual(["applied", "last_admin"]);
      const active = (await store.listUsers()).filter(
        (user) => user.role === "admin" && user.disabledAt === null,
      );
      expect(active).toHaveLength(1);
    });

    it("refuses a username that is already taken", async () => {
      const id = await addUser("user");
      const existing = await store.findUserById(id);
      if (existing === undefined) throw new Error("no user");
      expect(await store.insertUser({ ...existing, id: randomUUID() })).toBe(false);
    });

    it("deletes the sessions of the changed user only, when asked", async () => {
      const auth = createAuthStore(database);
      const first = await addUser("user");
      const second = await addUser("user");
      for (const [index, userId] of [first, first, second].entries()) {
        await auth.insertSession({
          id: randomUUID(),
          userId,
          refreshTokenHash: `hash-${String(index)}`,
          deviceName: "Phone",
          expiresAt: now,
          lastUsedAt: now,
        });
      }
      const change = { revokeSessions: false, keepAnAdmin: false };
      await store.applyUserChange(first, {}, change);
      await store.applyUserChange(first, { quotaBytes: 1 }, { ...change, revokeSessions: true });
      const remaining =
        database.dialect === "sqlite"
          ? database.db.select().from(sqliteSchema.sessions).all()
          : await database.db.select().from(postgresSchema.sessions);
      expect(remaining.map((session) => session.userId)).toEqual([second]);
    });

    it("sums media bytes and saved bytes per user", async () => {
      const first = await addUser("user");
      const second = await addUser("user");
      await addMedia(first, 100, 400);
      await addMedia(first, 50, null);
      await addMedia(second, 10, 10);
      const usage = await store.usageByUser();
      expect(usage.find((row) => row.userId === first)).toEqual({
        userId: first,
        usedBytes: 150,
        savedBytes: 300,
      });
      expect(usage.find((row) => row.userId === second)).toMatchObject({
        usedBytes: 10,
        savedBytes: 0,
      });
    });
  });
}

describeStore("SQLite", async () => {
  const directory = await mkdtemp(join(tmpdir(), "fotobunker-users-store-"));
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
  console.warn("TEST_POSTGRES_URL is not set: skipping the Postgres user store tests");
}
