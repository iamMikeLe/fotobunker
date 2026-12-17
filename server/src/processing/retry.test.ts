import { describe, expect, it } from "vitest";
import { decideRetry, type RetryPolicy } from "./retry.js";

const policy: RetryPolicy = { maxAttempts: 3, baseDelayMs: 1000, maxDelayMs: 3000 };
const now = new Date("2026-01-01T00:00:00Z");

describe("decideRetry", () => {
  it("retries after a growing delay, then stops at the maximum", () => {
    expect(decideRetry(1, now, policy)).toEqual({
      status: "pending",
      runAfter: new Date("2026-01-01T00:00:01Z"),
    });
    expect(decideRetry(2, now, policy)).toEqual({
      status: "pending",
      runAfter: new Date("2026-01-01T00:00:02Z"),
    });
    expect(decideRetry(3, now, policy)).toEqual({ status: "failed" });
  });

  it("never waits longer than the maximum delay", () => {
    const longPolicy = { ...policy, maxAttempts: 10 };
    expect(decideRetry(9, now, longPolicy)).toEqual({
      status: "pending",
      runAfter: new Date("2026-01-01T00:00:03Z"),
    });
  });
});
