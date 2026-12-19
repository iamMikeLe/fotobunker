import { Type } from "typebox";
import { Value } from "typebox/value";
import { HttpError } from "../api/errors.js";
import { Sha256 } from "../api/shared-schemas.js";
import type { Gps } from "../database/types.js";
import { PresetNameSchema } from "../presets/schemas.js";

/** What the phone says about a file in the tus `Upload-Metadata` header; the server checks it against the bytes. */
export interface UploadMetadata {
  sha256: string;
  /** Checksum of the original file when the upload is a smaller copy of it; null when it is the original. */
  originalSha256: string | null;
  takenAt: Date;
  /** IANA zone name, fixed offset (`+02:00`) or `Z`; null when the phone does not know it. */
  timezone: string | null;
  kind: "photo" | "video";
  mime: string;
  width: number;
  height: number;
  durationMs: number | null;
  hdr: boolean;
  preset: string | null;
  originalBytes: number;
  gps: Gps | null;
}

/** The keys the server keeps from `Upload-Metadata`; anything else the phone sends is dropped. */
export const uploadMetadataKeys = [
  "sha256",
  "original_sha256",
  "taken_at",
  "timezone",
  "kind",
  "mime",
  "width",
  "height",
  "duration_ms",
  "hdr",
  "preset",
  "original_bytes",
  "latitude",
  "longitude",
] as const;

const kindSchema = Type.Union([Type.Literal("photo"), Type.Literal("video")]);
// Only an instant: an offset or `Z` is required, so local time is never read as UTC.
const instantPattern = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?(Z|[+-]\d{2}:\d{2})$/;
const wholeNumber = /^\d{1,15}$/;
/** The largest value of the 32-bit integer columns (width, height, duration). */
const largestColumnValue = 2_147_483_647;

function fail(message: string): never {
  throw new HttpError(400, `Upload-Metadata: ${message}`);
}

function text(raw: Record<string, string | null>, key: string): string | undefined {
  const value = raw[key];
  return value === null || value === undefined || value === "" ? undefined : value;
}

function required(raw: Record<string, string | null>, key: string): string {
  return text(raw, key) ?? fail(`\`${key}\` is required`);
}

function whole(
  raw: Record<string, string | null>,
  key: string,
  limit = Number.MAX_SAFE_INTEGER,
): number | undefined {
  const value = text(raw, key);
  if (value === undefined) return undefined;
  if (!wholeNumber.test(value)) fail(`\`${key}\` must be a whole number`);
  const number = Number(value);
  if (number > limit) fail(`\`${key}\` is too large`);
  return number;
}

function decimal(
  raw: Record<string, string | null>,
  key: string,
  limit: number,
): number | undefined {
  const value = text(raw, key);
  if (value === undefined) return undefined;
  const number = Number(value);
  if (!Number.isFinite(number) || Math.abs(number) > limit) fail(`\`${key}\` is out of range`);
  return number;
}

// A fixed offset such as +02:00 or -05:30, within the range Java and Android accept (up to 18:00).
const offsetZone = /^[+-](?:(?:0\d|1[0-7]):[0-5]\d|18:00)$/;

function zone(value: string | undefined): string | null {
  if (value === undefined) return null;
  if (value === "Z" || offsetZone.test(value)) return value;
  try {
    new Intl.DateTimeFormat("en-US", { timeZone: value });
  } catch {
    fail("`timezone` must be an IANA zone name or a fixed offset such as +02:00");
  }
  // Intl also takes offsets without a colon, such as +0200; only the +HH:MM form is allowed.
  if (/^[+-]/.test(value))
    fail("`timezone` must be an IANA zone name or a fixed offset such as +02:00");
  return value;
}

function gps(raw: Record<string, string | null>): Gps | null {
  const latitude = decimal(raw, "latitude", 90);
  const longitude = decimal(raw, "longitude", 180);
  if (latitude === undefined && longitude === undefined) return null;
  if (latitude === undefined || longitude === undefined) fail("GPS needs both coordinates");
  return { latitude, longitude };
}

/** Reads and checks the decoded metadata of an upload; throws a 400 `HttpError` for anything wrong. */
export function parseUploadMetadata(raw: Record<string, string | null>): UploadMetadata {
  const sha256 = required(raw, "sha256");
  if (!Value.Check(Sha256, sha256)) fail("`sha256` must be 64 lowercase hex characters");
  const originalSha256 = text(raw, "original_sha256");
  if (originalSha256 !== undefined && !Value.Check(Sha256, originalSha256)) {
    fail("`original_sha256` must be 64 lowercase hex characters");
  }
  const takenAtText = required(raw, "taken_at");
  const takenAt = new Date(takenAtText);
  if (!instantPattern.test(takenAtText) || Number.isNaN(takenAt.getTime())) {
    fail("`taken_at` must be an ISO 8601 time with an offset or Z, such as 2024-06-15T08:30:00Z");
  }
  const kind = required(raw, "kind");
  if (!Value.Check(kindSchema, kind)) fail("`kind` must be photo or video");
  const preset = text(raw, "preset");
  if (preset !== undefined && !Value.Check(PresetNameSchema, preset)) fail("unknown `preset`");
  const width = whole(raw, "width", largestColumnValue);
  const height = whole(raw, "height", largestColumnValue);
  const originalBytes = whole(raw, "original_bytes");
  if (!width || !height) fail("`width` and `height` are required and at least 1");
  if (originalBytes === undefined) fail("`original_bytes` is required");
  return {
    sha256,
    originalSha256: originalSha256 ?? null,
    takenAt,
    timezone: zone(text(raw, "timezone")),
    kind,
    mime: required(raw, "mime"),
    width,
    height,
    durationMs: whole(raw, "duration_ms", largestColumnValue) ?? null,
    hdr: text(raw, "hdr") === "true",
    preset: preset ?? null,
    originalBytes,
    gps: gps(raw),
  };
}
