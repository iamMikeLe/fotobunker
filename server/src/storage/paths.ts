import { posix, resolve, sep } from "node:path";
import { usernamePattern } from "../users/schemas.js";

/** Thrown when a username, media id, extension, date or path cannot be used to build a safe path. */
export class StoragePathError extends Error {}

const usernameRegExp = new RegExp(usernamePattern);
export const mediaIdPattern = /^[a-z0-9_-]{1,64}$/i;
const extensionPattern = /^[a-z0-9]{1,8}$/i;

export interface MediaPathInput {
  username: string;
  mediaId: string;
  /** From the detected file type, never from a name the client sent. */
  extension: string;
  takenAt: Date;
  /** The IANA zone or fixed offset (`+02:00`) the photo was taken in. Missing or unknown means UTC. */
  timezone?: string | null;
}

/** `library/<username>/<yyyy>/<mm>/<yyyymmdd>_<hhmmss>_<media id>.<ext>`, with the date in the photo's own zone. */
export function buildMediaPath(input: MediaPathInput): string {
  if (!usernameRegExp.test(input.username)) {
    throw new StoragePathError("Invalid username for a storage path");
  }
  if (!mediaIdPattern.test(input.mediaId))
    throw new StoragePathError("Invalid media id for a storage path");
  if (!extensionPattern.test(input.extension))
    throw new StoragePathError("Invalid file extension for a storage path");
  const utcYear = input.takenAt.getUTCFullYear();
  if (Number.isNaN(utcYear) || utcYear < 1000 || utcYear > 9999)
    throw new StoragePathError("Invalid date for a storage path (year must be 1000-9999)");

  const { year, month, day, hour, minute, second } = localDateParts(input.takenAt, input.timezone);
  const extension = input.extension.toLowerCase();
  const name = `${year}${month}${day}_${hour}${minute}${second}_${input.mediaId}.${extension}`;
  return posix.join("library", input.username, year, month, name);
}

function localDateParts(date: Date, timezone: string | null | undefined) {
  const parts = new Map<string, string>();
  for (const part of formatter(timezone).formatToParts(date)) parts.set(part.type, part.value);
  const part = (name: string) => parts.get(name) ?? "00";
  return {
    year: part("year"),
    month: part("month"),
    day: part("day"),
    hour: part("hour"),
    minute: part("minute"),
    second: part("second"),
  };
}

function formatter(timezone: string | null | undefined): Intl.DateTimeFormat {
  const options: Intl.DateTimeFormatOptions = {
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    hourCycle: "h23",
  };
  try {
    return new Intl.DateTimeFormat("en-US", { ...options, timeZone: timezone || "UTC" });
  } catch {
    return new Intl.DateTimeFormat("en-US", { ...options, timeZone: "UTC" }); // unknown zone name
  }
}

/** Joins a relative key onto the root, refusing anything that is not plainly a path below it. */
export function resolveInside(root: string, relativePath: string): string {
  const segments = relativePath.split("/");
  const plain = segments.every((segment) => segment !== "" && segment !== "." && segment !== "..");
  if (!plain || relativePath.includes("\0") || relativePath.includes("\\")) {
    throw new StoragePathError("Invalid storage path");
  }
  const absoluteRoot = resolve(root);
  const absolutePath = resolve(absoluteRoot, relativePath);
  if (!absolutePath.startsWith(absoluteRoot + sep))
    throw new StoragePathError("Storage path leaves the data folder");
  return absolutePath;
}
