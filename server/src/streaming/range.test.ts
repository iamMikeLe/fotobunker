import { describe, expect, it } from "vitest";
import { parseRange } from "./range.js";

describe("parseRange", () => {
  it.each([
    ["bytes=0-3", { status: "partial", start: 0, end: 3 }],
    ["bytes=2-", { status: "partial", start: 2, end: 9 }],
    ["bytes=-3", { status: "partial", start: 7, end: 9 }],
    ["bytes=9-9", { status: "partial", start: 9, end: 9 }],
    ["bytes=5-100", { status: "partial", start: 5, end: 9 }],
    ["bytes=-20", { status: "partial", start: 0, end: 9 }],
    ["BYTES=0-0", { status: "partial", start: 0, end: 0 }],
  ])("reads %s", (header, expected) => {
    expect(parseRange(header, 10)).toEqual(expected);
  });

  it.each(["bytes=10-", "bytes=10-12", "bytes=-0"])("cannot satisfy %s", (header) => {
    expect(parseRange(header, 10)).toEqual({ status: "unsatisfiable" });
  });

  it("cannot satisfy any range of an empty file", () => {
    expect(parseRange("bytes=0-", 0)).toEqual({ status: "unsatisfiable" });
  });

  it.each([
    undefined,
    "",
    "items=0-1",
    "bytes=abc",
    "bytes=5-2",
    "bytes=-",
    "bytes=1-2-3",
    "bytes=0-1,3-4",
  ])("ignores %s and sends the whole file", (header) => {
    expect(parseRange(header, 10)).toEqual({ status: "full" });
  });
});
