import { randomUUID } from "node:crypto";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import pg from "pg";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { createAuthStore, type AuthStore } from "../src/auth/store.js";
import { openDatabase, type Database } from "../src/database/connection.js";
import { migrateDatabase } from "../src/database/migrate.js";

const postgresUrl = process.env["TEST_POSTGRES_URL"];
const now = new Date("2026-01-01T00:00:00Z");

/** The queries sign-in relies on must behave the same on every dialect. */
function describeStore(
  name: string,
  open: () => Promise<{ database: Database; cleanup: () => Promise<void> }>,
) {
  describe(name, () => {
    let database: Database;
    let cleanup: () => Promise<void>;
    let store: AuthStore;

    beforeEach(async () => {
      ({ database, cleanup } = await open());
      await migrateDatabase(database);
      store = createAuthStore(database);
    });

    afterEach(async () => {
      await database.close();
      await cleanup();
    });

    async function addUserWithSession(refreshTokenHash = "hash-1") {
      const userId = randomUUID();
      const sessionId = randomUUID();
      await store.insertUser({
        id: userId,
        username: `user-${userId}`,
        passwordHash: "x",
        role: "user",
        createdAt: now,
      });
      await store.insertSession({
        id: sessionId,
        userId,
        refreshTokenHash,
        deviceName: "Phone",
        expiresAt: now,
        lastUsedAt: now,
      });
      return { userId, sessionId };
    }

    it("stores and finds users", async () => {
      expect(await store.countUsers()).toBe(0);
      const { userId } = await addUserWithSession();
      expect(await store.countUsers()).toBe(1);
      expect((await store.findUserById(userId))?.username).toBe(`user-${userId}`);
      expect((await store.findUserByUsername(`user-${userId}`))?.id).toBe(userId);
      expect(await store.findUserByUsername("nobody")).toBeUndefined();
    });

    it("rotates a session only when the expected hash is still current", async () => {
      const { sessionId } = await addUserWithSession("hash-1");
      const change = { refreshTokenHash: "hash-2", expiresAt: now, lastUsedAt: now };

      expect(await store.rotateSession(sessionId, "hash-1", change)).toBe(true);
      expect(await store.rotateSession(sessionId, "hash-1", change)).toBe(false);
      expect((await store.findSession(sessionId))?.refreshTokenHash).toBe("hash-2");
    });

    it("deletes the sessions that expired and keeps the others", async () => {
      const expired = await addUserWithSession("hash-expired");
      const expiring = await addUserWithSession("hash-expiring");
      const active = await addUserWithSession("hash-active");
      const rotation = (expiresAt: Date) => ({
        refreshTokenHash: "next",
        expiresAt,
        lastUsedAt: now,
      });
      // A session that was refreshed has a later expiry and stays.
      await store.rotateSession(active.sessionId, "hash-active", {
        ...rotation(new Date(now.getTime() + 1000)),
        refreshTokenHash: "hash-active-2",
      });
      await store.rotateSession(expiring.sessionId, "hash-expiring", {
        ...rotation(new Date(now.getTime() - 1)),
        refreshTokenHash: "hash-expiring-2",
      });

      // `addUserWithSession` sessions expire at `now`, so they are expired at `now` exactly.
      expect(await store.deleteExpiredSessions(now)).toBe(2);
      expect(await store.findSession(expired.sessionId)).toBeUndefined();
      expect(await store.findSession(expiring.sessionId)).toBeUndefined();
      expect(await store.findSession(active.sessionId)).toBeDefined();
      expect(await store.deleteExpiredSessions(now)).toBe(0);
    });

    it("deletes a session only for its own user when a user is named", async () => {
      const { userId, sessionId } = await addUserWithSession();
      await store.deleteSession(sessionId, randomUUID());
      expect(await store.findSession(sessionId)).toBeDefined();
      await store.deleteSession(sessionId, userId);
      expect(await store.findSession(sessionId)).toBeUndefined();
    });
  });
}

describeStore("SQLite", async () => {
  const directory = await mkdtemp(join(tmpdir(), "fotobunker-auth-store-"));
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
      // The pool is closed before this runs; force-drop in case a backend lingers.
      cleanup: async () => {
        await admin.query(`drop database ${name} with (force)`);
        await admin.end();
      },
    };
  });
} else {
  console.warn("TEST_POSTGRES_URL is not set: skipping the Postgres auth store tests");
}
