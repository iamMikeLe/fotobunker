import { describe, expect, it } from "vitest";
import { startSessionSweep } from "./expired-sessions.js";
import type { AuthStore } from "./store.js";

function storeThatRecords(outcome: () => Promise<number>) {
  const cutoffs: Date[] = [];
  const store = {
    deleteExpiredSessions: (cutoff: Date) => {
      cutoffs.push(cutoff);
      return outcome();
    },
  } as unknown as AuthStore; // a partial mock: the sweep uses only this one query
  return { store, cutoffs };
}

describe("startSessionSweep", () => {
  it("removes the expired sessions when it starts, as of the clock's time", async () => {
    const { store, cutoffs } = storeThatRecords(() => Promise.resolve(3));
    const at = new Date("2026-05-05T10:00:00Z");
    const stop = startSessionSweep(
      store,
      () => undefined,
      () => at,
    );
    await stop();
    expect(cutoffs).toEqual([at]);
  });

  it("reports a failure and stops cleanly", async () => {
    const failure = new Error("database is down");
    const { store } = storeThatRecords(() => Promise.reject(failure));
    const errors: unknown[] = [];
    const stop = startSessionSweep(store, (error) => errors.push(error));
    await stop();
    expect(errors).toEqual([failure]);
  });
});
