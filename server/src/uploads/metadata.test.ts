import { describe, expect, it } from "vitest";
import { HttpError } from "../api/errors.js";
import { parseUploadMetadata } from "./metadata.js";

const valid = {
  sha256: "a".repeat(64),
  taken_at: "2024-06-15T10:30:00+02:00",
  kind: "photo",
  mime: "image/jpeg",
  width: "4080",
  height: "3060",
  original_bytes: "5278765",
};

describe("parseUploadMetadata", () => {
  it("reads the required fields and the defaults", () => {
    const metadata = parseUploadMetadata(valid);
    expect(metadata).toMatchObject({
      sha256: "a".repeat(64),
      kind: "photo",
      width: 4080,
      height: 3060,
      originalBytes: 5278765,
      hdr: false,
      preset: null,
      timezone: null,
      durationMs: null,
      gps: null,
      originalSha256: null,
    });
    expect(metadata.takenAt.toISOString()).toBe("2024-06-15T08:30:00.000Z");
  });

  it("reads the checksum of the original file", () => {
    expect(parseUploadMetadata({ ...valid, original_sha256: "b".repeat(64) })).toMatchObject({
      originalSha256: "b".repeat(64),
    });
  });

  it("reads the optional fields", () => {
    const metadata = parseUploadMetadata({
      ...valid,
      timezone: "Europe/Paris",
      hdr: "true",
      preset: "balanced",
      duration_ms: "1500",
      latitude: "48.85",
      longitude: "2.35",
    });
    expect(metadata).toMatchObject({
      timezone: "Europe/Paris",
      hdr: true,
      preset: "balanced",
      durationMs: 1500,
      gps: { latitude: 48.85, longitude: 2.35 },
    });
  });

  it.each(["+02:00", "-05:30", "+00:00", "+18:00", "Z", "UTC"])(
    "keeps the fixed-offset or UTC time zone %s as given",
    (timezone) => {
      expect(parseUploadMetadata({ ...valid, timezone }).timezone).toBe(timezone);
    },
  );

  it.each([
    "+2:00",
    "0200",
    "+0200",
    "+02",
    "+19:00",
    "-18:01",
    "+02:60",
    "+02:00:00",
    "z",
    "+ 02:00",
  ])("refuses the malformed offset %j with a 400", (timezone) => {
    expect(() => parseUploadMetadata({ ...valid, timezone })).toThrow(HttpError);
  });

  it("keeps the largest numbers the database columns hold", () => {
    expect(
      parseUploadMetadata({
        ...valid,
        width: "2147483647",
        height: "2147483647",
        duration_ms: "2147483647",
        original_bytes: "999999999999999",
        latitude: "-90",
        longitude: "180",
      }),
    ).toMatchObject({
      width: 2147483647,
      height: 2147483647,
      durationMs: 2147483647,
      originalBytes: 999999999999999,
      gps: { latitude: -90, longitude: 180 },
    });
  });

  it.each([
    ["a time without an offset", { taken_at: "2024-06-15T10:30:00" }],
    ["a bad checksum", { sha256: "xyz" }],
    ["a bad original checksum", { original_sha256: "ABC" }],
    ["an unknown preset", { preset: "ultra" }],
    ["an unknown time zone", { timezone: "Mars/Base" }],
    ["a missing width", { width: undefined }],
    ["only one GPS coordinate", { latitude: "1" }],
    ["a latitude out of range", { latitude: "91", longitude: "0" }],
    ["a longitude out of range", { latitude: "0", longitude: "180.5" }],
    ["a width larger than its column", { width: "2147483648" }],
    ["a height larger than its column", { height: "2147483648" }],
    ["a duration larger than its column", { duration_ms: "2147483648" }],
    ["an original size with too many digits", { original_bytes: "1000000000000000" }],
  ])("refuses %s with a 400", (_name, change) => {
    const raw: Record<string, string | null | undefined> = { ...valid, ...change };
    const clean = Object.fromEntries(
      Object.entries(raw).filter(
        (entry): entry is [string, string | null] => entry[1] !== undefined,
      ),
    );
    expect(() => parseUploadMetadata(clean)).toThrow(HttpError);
    try {
      parseUploadMetadata(clean);
    } catch (error) {
      expect(error).toMatchObject({ statusCode: 400 });
    }
  });
});
