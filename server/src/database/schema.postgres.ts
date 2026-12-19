import { sql } from "drizzle-orm";
import {
  bigint,
  boolean,
  index,
  integer,
  jsonb,
  pgTable,
  primaryKey,
  text,
  timestamp as pgTimestamp,
  uniqueIndex,
} from "drizzle-orm/pg-core";
import type { Gps, JobPayload } from "./types.js";

// Keep in step with schema.sqlite.ts: same tables and columns, dialect-specific builders.
const timestamp = (name: string) => pgTimestamp(name, { withTimezone: true, mode: "date" });

export const users = pgTable("users", {
  id: text("id").primaryKey(),
  username: text("username").notNull().unique(),
  passwordHash: text("password_hash").notNull(),
  role: text("role", { enum: ["admin", "user"] }).notNull(),
  quotaBytes: bigint("quota_bytes", { mode: "number" }),
  createdAt: timestamp("created_at").notNull(),
  disabledAt: timestamp("disabled_at"),
  /** When an admin removed the user; they are deleted for good 30 days later unless restored. */
  removedAt: timestamp("removed_at"),
  /** Set when the final deletion starts; from then on the user can no longer be restored. */
  purgeStartedAt: timestamp("purge_started_at"),
});

export const sessions = pgTable(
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

export const media = pgTable(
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
    bytes: bigint("bytes", { mode: "number" }).notNull(),
    width: integer("width").notNull(),
    height: integer("height").notNull(),
    durationMs: integer("duration_ms"),
    takenAt: timestamp("taken_at").notNull(),
    timezone: text("timezone"),
    mime: text("mime").notNull(),
    hdr: boolean("hdr").notNull().default(false),
    preset: text("preset"),
    originalBytes: bigint("original_bytes", { mode: "number" }),
    gps: jsonb("gps").$type<Gps>(),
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

export const albums = pgTable(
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

export const albumMedia = pgTable(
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

export const jobs = pgTable(
  "jobs",
  {
    id: text("id").primaryKey(),
    type: text("type").notNull(),
    payload: jsonb("payload").$type<JobPayload>().notNull(),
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
    index("jobs_media_id_idx").on(sql`(${table.payload}->>'mediaId')`),
  ],
);

export const settings = pgTable("settings", {
  key: text("key").primaryKey(),
  value: text("value").notNull(),
  updatedAt: timestamp("updated_at").notNull(),
});
