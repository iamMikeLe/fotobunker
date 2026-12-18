import { describe, expect, it } from "vitest";
import { summarizeOwnStorage } from "./own-usage.js";

describe("summarizeOwnStorage", () => {
  it("reports used and saved bytes with the quota", () => {
    expect(summarizeOwnStorage({ usedBytes: 600, savedBytes: 400 }, 1000)).toEqual({
      usedBytes: 600,
      savedBytes: 400,
      quotaBytes: 1000,
    });
  });

  it("is zero for a user with no media and keeps a missing quota as null", () => {
    expect(summarizeOwnStorage(undefined, null)).toEqual({
      usedBytes: 0,
      savedBytes: 0,
      quotaBytes: null,
    });
  });
});
