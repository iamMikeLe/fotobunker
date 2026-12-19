import { sql } from "drizzle-orm";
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
    const events: string[] = [];
    const stopQueue = app.jobQueue.stop;
    const stop = vi.spyOn(app.jobQueue, "stop").mockImplementation(async () => {
      await stopQueue();
      events.push("queue stopped");
    });
    const closeDatabase = app.database.close;
    vi.spyOn(app.database, "close").mockImplementation(async () => {
      events.push("database closing");
      await closeDatabase();
    });

    await app.close();

    expect(stop).toHaveBeenCalledTimes(1);
    expect(events).toEqual(["queue stopped", "database closing"]);
    const { database } = app;
    if (database.dialect !== "sqlite") throw new Error("SQLite only");
    expect(() => database.db.all(sql`select 1`)).toThrow(/not open/);
  });
});
