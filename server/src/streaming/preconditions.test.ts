import { describe, expect, it } from "vitest";
import { matchesIfNoneMatch, matchesIfRange } from "./preconditions.js";

describe("matchesIfNoneMatch", () => {
  it("matches the tag, a weak copy of it, a list that holds it and *", () => {
    expect(matchesIfNoneMatch('"a"', '"a"')).toBe(true);
    expect(matchesIfNoneMatch('W/"a"', '"a"')).toBe(true);
    expect(matchesIfNoneMatch('"b", "a"', '"a"')).toBe(true);
    expect(matchesIfNoneMatch("*", '"a"')).toBe(true);
  });

  it("does not match another tag or a missing header", () => {
    expect(matchesIfNoneMatch('"b"', '"a"')).toBe(false);
    expect(matchesIfNoneMatch(undefined, '"a"')).toBe(false);
  });
});

describe("matchesIfRange", () => {
  it("accepts a missing header and the exact strong tag", () => {
    expect(matchesIfRange(undefined, '"a"')).toBe(true);
    expect(matchesIfRange('"a"', '"a"')).toBe(true);
  });

  it("rejects another tag, a weak tag and a date", () => {
    expect(matchesIfRange('"b"', '"a"')).toBe(false);
    expect(matchesIfRange('W/"a"', '"a"')).toBe(false);
    expect(matchesIfRange("Wed, 21 Oct 2015 07:28:00 GMT", '"a"')).toBe(false);
  });
});
