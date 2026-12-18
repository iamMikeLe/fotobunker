import { describe, expect, it } from "vitest";
import { fitsQuota } from "./quota.js";

describe("fitsQuota", () => {
  it("allows a file that ends exactly at the quota", () => {
    expect(fitsQuota({ quotaBytes: 1000, usedBytes: 600, incomingBytes: 400 })).toBe(true);
  });

  it("refuses a file one byte over the quota", () => {
    expect(fitsQuota({ quotaBytes: 1000, usedBytes: 600, incomingBytes: 401 })).toBe(false);
  });

  it("has no limit when the quota is null", () => {
    expect(fitsQuota({ quotaBytes: null, usedBytes: 10 ** 12, incomingBytes: 10 ** 12 })).toBe(
      true,
    );
  });
});
