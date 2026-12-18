import { randomUUID } from "node:crypto";
import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import pg from "pg";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { openDatabase, type Database } from "../src/database/connection.js";
import { migrateDatabase } from "../src/database/migrate.js";
import { readDefaultPreset } from "../src/presets/default-preset.js";
import { createSettingsStore, type SettingsStore } from "../src/settings/store.js";

const postgresUrl = process.env["TEST_POSTGRES_URL"];
const now = new Date("2026-01-01T00:00:00Z");

/** The settings queries must behave the same on every dialect. */
function describeStore(
  name: string,
  open: () => Promise<{ database: Database; cleanup: () => Promise<void> }>,
) {
  describe(name, () => {
    let database: Database;
    let cleanup: () => Promise<void>;
    let store: SettingsStore;

    beforeEach(async () => {
      ({ database, cleanup } = await open());
      await migrateDatabase(database);
      store = createSettingsStore(database);
    });

    afterEach(async () => {
      await database.close();
      await cleanup();
    });

    it("returns undefined for a key that was never set", async () => {
      expect(await store.get("missing")).toBeUndefined();
    });

    it("stores a value, and a second set replaces it", async () => {
      await store.set("key", "first", now);
      expect(await store.get("key")).toBe("first");
      await store.set("key", "second", now);
      expect(await store.get("key")).toBe("second");
    });

    it("keeps the first value when a setting is set if missing", async () => {
      expect(await store.setIfMissing("key", "first", now)).toBe("first");
      expect(await store.setIfMissing("key", "second", now)).toBe("first");
      expect(await store.get("key")).toBe("first");
    });

    it("does not replace a value that set already stored", async () => {
      await store.set("key", "stored", now);
      expect(await store.setIfMissing("key", "other", now)).toBe("stored");
    });

    it("returns the same value to two concurrent set-if-missing calls", async () => {
      const [first, second] = await Promise.all([
        store.setIfMissing("key", "a", now),
        store.setIfMissing("key", "b", now),
      ]);
      expect(first).toBe(second);
      expect(await store.get("key")).toBe(first);
    });

    it("reads an unknown stored default preset back as balanced", async () => {
      await store.set("default_preset", "ultra", now);
      expect(await readDefaultPreset(store)).toBe("balanced");
      await store.set("default_preset", "space_saver", now);
      expect(await readDefaultPreset(store)).toBe("space_saver");
    });
  });
}

describeStore("SQLite", async () => {
  const directory = await mkdtemp(join(tmpdir(), "fotobunker-settings-store-"));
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
  console.warn("TEST_POSTGRES_URL is not set: skipping the Postgres settings store tests");
}
