import type * as sqliteSchema from "./schema.sqlite.js";

/** Where a photo or video was taken. */
export interface Gps {
  latitude: number;
  longitude: number;
}

/** Job input; each job type defines its own keys. */
export type JobPayload = Record<string, unknown>;

// Row types are inferred from the SQLite schema; schema.test.ts checks that Postgres infers the same.
export type User = typeof sqliteSchema.users.$inferSelect;
export type NewUser = typeof sqliteSchema.users.$inferInsert;
export type Session = typeof sqliteSchema.sessions.$inferSelect;
export type NewSession = typeof sqliteSchema.sessions.$inferInsert;
export type Media = typeof sqliteSchema.media.$inferSelect;
export type NewMedia = typeof sqliteSchema.media.$inferInsert;
export type Album = typeof sqliteSchema.albums.$inferSelect;
export type NewAlbum = typeof sqliteSchema.albums.$inferInsert;
export type AlbumMedia = typeof sqliteSchema.albumMedia.$inferSelect;
export type NewAlbumMedia = typeof sqliteSchema.albumMedia.$inferInsert;
export type Job = typeof sqliteSchema.jobs.$inferSelect;
export type NewJob = typeof sqliteSchema.jobs.$inferInsert;
export type Setting = typeof sqliteSchema.settings.$inferSelect;
export type NewSetting = typeof sqliteSchema.settings.$inferInsert;
