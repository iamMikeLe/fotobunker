import { access, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { dirname } from "node:path";
import { afterEach, describe, expect, it } from "vitest";
import { createTestApp, type TestApp } from "./app.js";

const created: TestApp[] = [];

async function createTracked(): Promise<TestApp> {
  const testApp = await createTestApp();
  created.push(testApp);
  return testApp;
}

afterEach(async () => {
  // close is safe to call twice, so apps a test already closed are fine here
  await Promise.all(created.splice(0).map((testApp) => testApp.close()));
});

describe("createTestApp", () => {
  it("builds the app on a temporary folder and removes it on close", async () => {
    const testApp = await createTracked();
    expect(testApp.dataDirectory.startsWith(tmpdir())).toBe(true);
    expect(dirname(testApp.databasePath)).toBe(testApp.dataDirectory);
    await writeFile(testApp.databasePath, "");

    const response = await testApp.app.inject({ method: "GET", url: "/api/v1/health" });
    expect(response.statusCode).toBe(200);

    await testApp.close();
    await expect(access(testApp.dataDirectory)).rejects.toThrow();
  });

  it("gives every call its own folder", async () => {
    const first = await createTracked();
    const second = await createTracked();
    expect(first.dataDirectory).not.toBe(second.dataDirectory);
  });
});
