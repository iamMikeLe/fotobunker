import { access, rm } from "node:fs/promises";
import { join } from "node:path";
import BetterSqlite3 from "better-sqlite3";
import { afterEach, describe, expect, it } from "vitest";
import { createTestApp, type TestApp } from "./helpers/app.js";

let testApp: TestApp | undefined;

afterEach(async () => {
  await testApp?.close();
  testApp = undefined;
});

describe("starting the app", () => {
  it("creates the data folders and migrates the database", async () => {
    testApp = await createTestApp();
    await testApp.app.ready();

    await access(join(testApp.dataDirectory, "library"));
    await access(join(testApp.dataDirectory, "cache"));
    const inspect = new BetterSqlite3(testApp.databasePath, { readonly: true });
    const tables = inspect
      .prepare<[], { name: string }>("SELECT name FROM sqlite_master WHERE type = 'table'")
      .all()
      .map((row) => row.name);
    inspect.close();
    expect(tables).toContain("users");
    expect(tables).toContain("media");
  });
});

describe("the first start", () => {
  it("stops with a clear message when ADMIN_PASSWORD is too long, without printing it", async () => {
    testApp = await createTestApp({ environment: { ADMIN_PASSWORD: "secret-".repeat(200) } });
    const message = await testApp.app.ready().then(
      () => "",
      (error: unknown) => (error instanceof Error ? error.message : "not an error"),
    );
    expect(message).toMatch(/ADMIN_PASSWORD must be at most 1024 characters/);
    expect(message).not.toContain("secret-");
  });

  it("starts an existing server whose .env still has an odd ADMIN_PASSWORD", async () => {
    testApp = await createTestApp();
    await testApp.app.ready();
    await testApp.app.close();
    const restarted = await createTestApp({
      environment: {
        DATA_DIR: testApp.dataDirectory,
        DATABASE_URL: testApp.databasePath,
        ADMIN_PASSWORD: "x".repeat(2000),
      },
    });
    try {
      await expect(restarted.app.ready()).resolves.toBeDefined();
    } finally {
      await restarted.app.close();
      // Its own empty folder; the data folder belongs to `testApp`.
      await rm(restarted.dataDirectory, { recursive: true, force: true });
    }
  });
});
