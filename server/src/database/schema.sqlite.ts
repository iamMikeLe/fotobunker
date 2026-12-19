import { sql } from "drizzle-orm";
import {
  index,
  integer,
  primaryKey,
  sqliteTable,
  text,
  uniqueIndex,
} from "drizzle-orm/sqlite-core";
import type { Gps, JobPayload } from "./types.js";

// Keep in step with schema.postgres.ts: same tables and columns, dialect-specific builders.
const timestamp = (name: string) => integer(name, { mode: "timestamp_ms" });

export const users = sqliteTable("users", {
  id: text("id").primaryKey(),
  username: text("username").notNull().unique(),
  passwordHash: text("password_hash").notNull(),
  role: text("role", { enum: ["admin", "user"] }).notNull(),
  quotaBytes: integer("quota_bytes"),
  createdAt: timestamp("created_at").notNull(),
  disabledAt: timestamp("disabled_at"),
  /** When an admin removed the user; they are deleted for good 30 days later unless restored. */
  removedAt: timestamp("removed_at"),
  /** Set when the final deletion starts; from then on the user can no longer be restored. */
  purgeStartedAt: timestamp("purge_started_at"),
});

export const sessions = sqliteTable(
  "sessions",
  {
    id: text("id").primaryKey(),
    userId: text("user_id")
      .notNull()
      .references(() => users.id, { onDelete: "cascade" }),
    refreshTokenHash: text("refresh_token_hash").notNull().unique(),
    deviceName: text("device_name").notNull(),
    expiresAt: timestamp("expires_at").notNull(),
    lastUsedAt: timestamp("last_used_at").notNull(),
  },
  (table) => [index("sessions_user_id_idx").on(table.userId)],
);

export const media = sqliteTable(
  "media",
  {
    id: text("id").primaryKey(),
    userId: text("user_id")
      .notNull()
      .references(() => users.id, { onDelete: "cascade" }),
    kind: text("kind", { enum: ["photo", "video"] }).notNull(),
    path: text("path").notNull(),
    sha256: text("sha256").notNull(),
    /** Checksum of the file as it was on the phone, when what was uploaded is a smaller copy of it. */
    originalSha256: text("original_sha256"),
    bytes: integer("bytes").notNull(),
    width: integer("width").notNull(),
    height: integer("height").notNull(),
    durationMs: integer("duration_ms"),
    takenAt: timestamp("taken_at").notNull(),
    timezone: text("timezone"),
    mime: text("mime").notNull(),
    hdr: integer("hdr", { mode: "boolean" }).notNull().default(false),
    preset: text("preset"),
    originalBytes: integer("original_bytes"),
    gps: text("gps", { mode: "json" }).$type<Gps>(),
    createdAt: timestamp("created_at").notNull(),
    deletedAt: timestamp("deleted_at"),
  },
  (table) => [
    uniqueIndex("media_user_id_sha256_idx").on(table.userId, table.sha256),
    index("media_user_id_original_sha256_idx").on(table.userId, table.originalSha256),
    index("media_timeline_idx").on(table.userId, sql`${table.takenAt} desc`, table.id),
    index("media_deleted_at_idx").on(table.deletedAt),
  ],
);

export const albums = sqliteTable(
  "albums",
  {
    id: text("id").primaryKey(),
    userId: text("user_id")
      .notNull()
      .references(() => users.id, { onDelete: "cascade" }),
    name: text("name").notNull(),
    coverMediaId: text("cover_media_id").references(() => media.id, { onDelete: "set null" }),
    createdAt: timestamp("created_at").notNull(),
  },
  (table) => [index("albums_user_id_idx").on(table.userId)],
);

export const albumMedia = sqliteTable(
  "album_media",
  {
    albumId: text("album_id")
      .notNull()
      .references(() => albums.id, { onDelete: "cascade" }),
    mediaId: text("media_id")
      .notNull()
      .references(() => media.id, { onDelete: "cascade" }),
    addedAt: timestamp("added_at").notNull(),
  },
  (table) => [
    primaryKey({ columns: [table.albumId, table.mediaId] }),
    index("album_media_media_id_idx").on(table.mediaId),
  ],
);

export const jobs = sqliteTable(
  "jobs",
  {
    id: text("id").primaryKey(),
    type: text("type").notNull(),
    payload: text("payload", { mode: "json" }).$type<JobPayload>().notNull(),
    status: text("status", { enum: ["pending", "running", "done", "failed"] })
      .notNull()
      .default("pending"),
    attempts: integer("attempts").notNull().default(0),
    runAfter: timestamp("run_after").notNull(),
    error: text("error"),
  },
  (table) => [
    index("jobs_status_run_after_idx").on(table.status, table.runAfter),
    // The thumbnail and poster lookups ask for the jobs of one media item
    index("jobs_media_id_idx").on(sql`json_extract(${table.payload}, '$.mediaId')`),
  ],
);

export const settings = sqliteTable("settings", {
  key: text("key").primaryKey(),
  value: text("value").notNull(),
  updatedAt: timestamp("updated_at").notNull(),
});
