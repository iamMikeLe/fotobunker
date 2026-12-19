import { afterEach, describe, expect, it, vi } from "vitest";
import { createTestApp, type TestApp } from "./helpers/app.js";

let testApp: TestApp | undefined;

afterEach(async () => {
  await testApp?.close();
  testApp = undefined;
});

describe("closing the app", () => {
  it("stops the job queue and closes the database", async () => {
    testApp = await createTestApp();
    const { app } = testApp;
    await app.ready();
    const stop = vi.spyOn(app.jobQueue, "stop");

    await app.close();

    expect(stop).toHaveBeenCalledTimes(1);
    expect(() => app.database.db.$client.prepare("SELECT 1")).toThrow(/not open/);
  });
});
