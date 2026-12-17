import { access, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { dirname } from "node:path";
import { describe, expect, it } from "vitest";
import { createTestApp } from "./app.js";

describe("createTestApp", () => {
  it("builds the app on a temporary folder and removes it on close", async () => {
    const testApp = await createTestApp();
    expect(dirname(testApp.dataDirectory)).toBe(dirname(tmpdir() + "/x"));
    expect(dirname(testApp.databasePath)).toBe(testApp.dataDirectory);
    await writeFile(testApp.databasePath, "");

    const response = await testApp.app.inject({ method: "GET", url: "/api/v1/health" });
    expect(response.statusCode).toBe(200);

    await testApp.close();
    await expect(access(testApp.dataDirectory)).rejects.toThrow();
  });

  it("gives every call its own folder", async () => {
    const first = await createTestApp();
    const second = await createTestApp();
    expect(first.dataDirectory).not.toBe(second.dataDirectory);
    await first.close();
    await second.close();
  });
});
