import type { Static } from "typebox";
import { Value } from "typebox/value";
import type { Media } from "../database/types.js";
import { PresetNameSchema } from "../presets/schemas.js";
import type { MediaItem } from "./schemas.js";

/** The row as the API shows it. Items saved before the phone reported the original size count as not shrunk. */
export function toMediaItem(row: Media): Static<typeof MediaItem> {
  return {
    id: row.id,
    kind: row.kind,
    sha256: row.sha256,
    bytes: row.bytes,
    originalBytes: row.originalBytes ?? row.bytes,
    width: row.width,
    height: row.height,
    durationMs: row.durationMs,
    takenAt: row.takenAt.toISOString(),
    timezone: row.timezone,
    mime: row.mime,
    hdr: row.hdr,
    preset: Value.Check(PresetNameSchema, row.preset) ? row.preset : null,
    gps: row.gps,
    createdAt: row.createdAt.toISOString(),
    deletedAt: row.deletedAt?.toISOString() ?? null,
  };
}
