import { describe, expect, it } from "vitest";
import { buildMediaPath, resolveInside, StoragePathError } from "./paths.js";

const base = { username: "alice", mediaId: "01JABC", extension: "jpg" };

describe("buildMediaPath", () => {
  it("builds library/<username>/<yyyy>/<mm>/<yyyymmdd>_<hhmmss>_<id>.<ext>", () => {
    const path = buildMediaPath({
      ...base,
      takenAt: new Date("2025-06-07T08:09:10Z"),
      timezone: "UTC",
    });
    expect(path).toBe("library/alice/2025/06/20250607_080910_01JABC.jpg");
  });

  it("uses the photo's own time zone: 23:30 on 31 December stays in that December", () => {
    // 23:30 in New York on 31 December is 04:30 UTC on 1 January.
    const takenAt = new Date("2025-01-01T04:30:00Z");
    const path = buildMediaPath({ ...base, takenAt, timezone: "America/New_York" });
    expect(path).toBe("library/alice/2024/12/20241231_233000_01JABC.jpg");
  });

  it("moves into the next month for a time zone ahead of UTC", () => {
    const takenAt = new Date("2025-02-28T23:30:00Z");
    const path = buildMediaPath({ ...base, takenAt, timezone: "Asia/Tokyo" });
    expect(path).toBe("library/alice/2025/03/20250301_083000_01JABC.jpg");
  });

  it("builds the date in a fixed-offset zone", () => {
    const takenAt = new Date("2024-06-30T22:30:00Z");
    expect(buildMediaPath({ ...base, takenAt, timezone: "+02:00" })).toContain(
      "/2024/07/20240701_003000_",
    );
    expect(buildMediaPath({ ...base, takenAt, timezone: "-05:30" })).toContain(
      "/2024/06/20240630_170000_",
    );
    expect(buildMediaPath({ ...base, takenAt, timezone: "Z" })).toContain(
      "/2024/06/20240630_223000_",
    );
  });

  it.each([null, undefined, "Not/AZone", ""])("falls back to UTC for time zone %j", (timezone) => {
    const takenAt = new Date("2024-02-29T23:59:59Z");
    expect(buildMediaPath({ ...base, takenAt, timezone })).toBe(
      "library/alice/2024/02/20240229_235959_01JABC.jpg",
    );
  });

  it("lowercases the extension", () => {
    const path = buildMediaPath({
      ...base,
      extension: "JPG",
      takenAt: new Date(0),
      timezone: null,
    });
    expect(path.endsWith(".jpg")).toBe(true);
  });

  it.each([
    ["username", { username: "../etc" }],
    ["username", { username: "a/b" }],
    ["username", { username: ".." }],
    ["username", { username: "" }],
    ["username", { username: "a\\b" }],
    ["username", { username: "a\0b" }],
    ["mediaId", { mediaId: "../../x" }],
    ["mediaId", { mediaId: "a/b" }],
    ["mediaId", { mediaId: "" }],
    ["extension", { extension: "jpg/../../x" }],
    ["extension", { extension: ".jpg" }],
    ["extension", { extension: "" }],
    ["extension", { extension: "toolongextension" }],
  ])("rejects a hostile %s", (_field, override) => {
    expect(() =>
      buildMediaPath({ ...base, ...override, takenAt: new Date(0), timezone: null }),
    ).toThrow(StoragePathError);
  });

  it.each(["0999-12-31T00:00:00Z", "+010000-01-01T00:00:00Z"])(
    "rejects the date %s outside years 1000-9999",
    (date) => {
      expect(() => buildMediaPath({ ...base, takenAt: new Date(date), timezone: null })).toThrow(
        StoragePathError,
      );
    },
  );

  it("rejects uppercase and trailing-dot usernames", () => {
    for (const username of ["Alice", "alice."]) {
      expect(() =>
        buildMediaPath({ ...base, username, takenAt: new Date(0), timezone: null }),
      ).toThrow(StoragePathError);
    }
  });

  it("rejects an invalid date", () => {
    expect(() => buildMediaPath({ ...base, takenAt: new Date("nope"), timezone: null })).toThrow(
      StoragePathError,
    );
  });
});

describe("resolveInside", () => {
  it("joins a relative path under the root", () => {
    expect(resolveInside("/data", "library/alice/x.jpg")).toBe("/data/library/alice/x.jpg");
  });

  it.each([
    "../x",
    "library/../../x",
    "/etc/passwd",
    "library/\0x",
    "",
    "library//x",
    "library/./x",
  ])("rejects %j", (relativePath) => {
    expect(() => resolveInside("/data", relativePath)).toThrow(StoragePathError);
  });
});
