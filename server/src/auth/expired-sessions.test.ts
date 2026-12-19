import { describe, expect, it, vi } from "vitest";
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

  it("reports a store that throws before it returns a promise, and tries again on the next run", async () => {
    const failure = new Error("database is locked");
    let calls = 0;
    const store = {
      deleteExpiredSessions: () => {
        calls += 1;
        throw failure;
      },
    } as unknown as AuthStore; // a partial mock: the sweep uses only this one query
    const errors: unknown[] = [];
    vi.useFakeTimers();
    try {
      const stop = startSessionSweep(store, (error) => errors.push(error));
      await vi.advanceTimersByTimeAsync(60 * 60 * 1000);
      await stop();
    } finally {
      vi.useRealTimers();
    }
    expect(calls).toBe(2);
    expect(errors).toEqual([failure, failure]);
  });
});
