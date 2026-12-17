import { access } from "node:fs/promises";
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
      .prepare("SELECT name FROM sqlite_master WHERE type = 'table'")
      .all()
      .map((row) => (row as { name: string }).name);
    inspect.close();
    expect(tables).toContain("users");
    expect(tables).toContain("media");
  });
});
