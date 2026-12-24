import { and, desc, eq, getTableColumns, inArray, isNull, lt, or, sql } from "drizzle-orm";
import type { BetterSQLite3Database } from "drizzle-orm/better-sqlite3";
import { albumMedia, albums, media } from "../database/schema.sqlite.js";
import type { AlbumStore } from "./store.js";

// Keep in step with store.postgres.ts.
export function createSqliteAlbumStore(db: BetterSQLite3Database): AlbumStore {
  const visibleItems = sql`select ${albumMedia.mediaId} as media_id, ${media.takenAt} as taken_at from ${albumMedia} join ${media} on ${media.id} = ${albumMedia.mediaId} where ${albumMedia.albumId} = ${albums.id} and ${media.userId} = ${albums.userId} and ${media.deletedAt} is null`;
  const summary = {
    id: albums.id,
    name: albums.name,
    createdAt: albums.createdAt,
    mediaCount: sql<number>`(select count(*) from (${visibleItems}) as visible)`.mapWith(Number),
    coverMediaId: sql<
      string | null
    >`coalesce((select media_id from (${visibleItems}) as visible where media_id = ${albums.coverMediaId}), (select media_id from (${visibleItems}) as visible order by taken_at desc, media_id desc limit 1))`,
  };
  const owned = (userId: string, id: string) => and(eq(albums.userId, userId), eq(albums.id, id));
  const hasAlbum = (tx: Pick<typeof db, "select">, userId: string, id: string) =>
    tx.select({ id: albums.id }).from(albums).where(owned(userId, id)).get() !== undefined;

  return {
    create: (album) => {
      db.insert(albums).values(album).run();
      return Promise.resolve();
    },
    list: (userId) =>
      Promise.resolve(
        db
          .select(summary)
          .from(albums)
          .where(eq(albums.userId, userId))
          .orderBy(desc(albums.createdAt), desc(albums.id))
          .all(),
      ),
    find: (userId, id) =>
      Promise.resolve(db.select(summary).from(albums).where(owned(userId, id)).get()),
    update: (userId, id, { name, coverMediaId }) =>
      Promise.resolve(
        db.transaction((tx) => {
          if (!hasAlbum(tx, userId, id)) return "no_album";
          if (coverMediaId) {
            const member = tx
              .select({ id: albumMedia.mediaId })
              .from(albumMedia)
              .where(and(eq(albumMedia.albumId, id), eq(albumMedia.mediaId, coverMediaId)))
              .get();
            if (member === undefined) return "not_in_album";
          }
          const changes = {
            ...(name === undefined ? {} : { name }),
            ...(coverMediaId === undefined ? {} : { coverMediaId }),
          };
          if (Object.keys(changes).length > 0) {
            tx.update(albums).set(changes).where(owned(userId, id)).run();
          }
          return "ok";
        }),
      ),
    delete: (userId, id) =>
      Promise.resolve(db.delete(albums).where(owned(userId, id)).returning().all().length > 0),
    addMedia: (userId, id, mediaIds, now) =>
      Promise.resolve(
        db.transaction((tx) => {
          if (!hasAlbum(tx, userId, id)) return "no_album";
          const distinct = [...new Set(mediaIds)];
          const found = tx
            .select({ id: media.id })
            .from(media)
            .where(and(eq(media.userId, userId), inArray(media.id, distinct)))
            .all();
          if (found.length !== distinct.length) return "no_media";
          tx.insert(albumMedia)
            .values(distinct.map((mediaId) => ({ albumId: id, mediaId, addedAt: now })))
            .onConflictDoNothing()
            .run();
          return "ok";
        }),
      ),
    removeMedia: (userId, id, mediaId) =>
      Promise.resolve(
        db.transaction((tx) => {
          if (!hasAlbum(tx, userId, id)) return false;
          tx.delete(albumMedia)
            .where(and(eq(albumMedia.albumId, id), eq(albumMedia.mediaId, mediaId)))
            .run();
          tx.update(albums)
            .set({ coverMediaId: null })
            .where(and(eq(albums.id, id), eq(albums.coverMediaId, mediaId)))
            .run();
          return true;
        }),
      ),
    removeManyMedia: (userId, id, mediaIds) =>
      Promise.resolve(
        db.transaction((tx) => {
          if (!hasAlbum(tx, userId, id)) return false;
          tx.delete(albumMedia)
            .where(and(eq(albumMedia.albumId, id), inArray(albumMedia.mediaId, mediaIds)))
            .run();
          tx.update(albums)
            .set({ coverMediaId: null })
            .where(and(eq(albums.id, id), inArray(albums.coverMediaId, mediaIds)))
            .run();
          return true;
        }),
      ),
    listMedia: (userId, id, { before, limit }) =>
      Promise.resolve(
        db.transaction((tx) => {
          if (!hasAlbum(tx, userId, id)) return undefined;
          return tx
            .select(getTableColumns(media))
            .from(albumMedia)
            .innerJoin(media, eq(media.id, albumMedia.mediaId))
            .where(
              and(
                eq(albumMedia.albumId, id),
                eq(media.userId, userId),
                isNull(media.deletedAt),
                before &&
                  or(
                    lt(media.takenAt, before.time),
                    and(eq(media.takenAt, before.time), lt(media.id, before.id)),
                  ),
              ),
            )
            .orderBy(desc(media.takenAt), desc(media.id))
            .limit(limit)
            .all();
        }),
      ),
  };
}
