import { and, desc, eq, getTableColumns, inArray, isNull, lt, or, sql } from "drizzle-orm";
import type { NodePgDatabase } from "drizzle-orm/node-postgres";
import { albumMedia, albums, media } from "../database/schema.postgres.js";
import type { AlbumStore } from "./store.js";

// Keep in step with store.sqlite.ts.
export function createPostgresAlbumStore(db: NodePgDatabase): AlbumStore {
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
  // With `lock`, the album row is held until the transaction ends, so it cannot be deleted mid-add.
  const hasAlbum = async (
    tx: Pick<typeof db, "select">,
    userId: string,
    id: string,
    lock = false,
  ) => {
    const query = tx.select({ id: albums.id }).from(albums).where(owned(userId, id));
    const [row] = await (lock ? query.for("share") : query);
    return row !== undefined;
  };

  return {
    create: async (album) => {
      await db.insert(albums).values(album);
    },
    list: (userId) =>
      db
        .select(summary)
        .from(albums)
        .where(eq(albums.userId, userId))
        .orderBy(desc(albums.createdAt), desc(albums.id)),
    find: async (userId, id) => {
      const [row] = await db.select(summary).from(albums).where(owned(userId, id));
      return row;
    },
    update: (userId, id, { name, coverMediaId }) =>
      db.transaction(async (tx): Promise<"ok" | "no_album" | "not_in_album"> => {
        if (!(await hasAlbum(tx, userId, id))) return "no_album";
        if (coverMediaId) {
          const [member] = await tx
            .select({ id: albumMedia.mediaId })
            .from(albumMedia)
            .where(and(eq(albumMedia.albumId, id), eq(albumMedia.mediaId, coverMediaId)));
          if (member === undefined) return "not_in_album";
        }
        const changes = {
          ...(name === undefined ? {} : { name }),
          ...(coverMediaId === undefined ? {} : { coverMediaId }),
        };
        if (Object.keys(changes).length > 0) {
          await tx.update(albums).set(changes).where(owned(userId, id));
        }
        return "ok";
      }),
    delete: async (userId, id) =>
      (await db.delete(albums).where(owned(userId, id)).returning({ id: albums.id })).length > 0,
    addMedia: (userId, id, mediaIds, now) =>
      db.transaction(async (tx): Promise<"ok" | "no_album" | "no_media"> => {
        if (!(await hasAlbum(tx, userId, id, true))) return "no_album";
        const distinct = [...new Set(mediaIds)];
        const found = await tx
          .select({ id: media.id })
          .from(media)
          .where(and(eq(media.userId, userId), inArray(media.id, distinct)))
          // Share locks keep a purge from deleting an item between this check and the insert.
          .for("share");
        if (found.length !== distinct.length) return "no_media";
        await tx
          .insert(albumMedia)
          .values(distinct.map((mediaId) => ({ albumId: id, mediaId, addedAt: now })))
          .onConflictDoNothing();
        return "ok";
      }),
    removeMedia: (userId, id, mediaId) =>
      db.transaction(async (tx) => {
        if (!(await hasAlbum(tx, userId, id))) return false;
        await tx
          .delete(albumMedia)
          .where(and(eq(albumMedia.albumId, id), eq(albumMedia.mediaId, mediaId)));
        await tx
          .update(albums)
          .set({ coverMediaId: null })
          .where(and(eq(albums.id, id), eq(albums.coverMediaId, mediaId)));
        return true;
      }),
    removeManyMedia: (userId, id, mediaIds) =>
      db.transaction(async (tx) => {
        if (!(await hasAlbum(tx, userId, id))) return false;
        await tx
          .delete(albumMedia)
          .where(and(eq(albumMedia.albumId, id), inArray(albumMedia.mediaId, mediaIds)));
        await tx
          .update(albums)
          .set({ coverMediaId: null })
          .where(and(eq(albums.id, id), inArray(albums.coverMediaId, mediaIds)));
        return true;
      }),
    listMedia: (userId, id, { before, limit }) =>
      db.transaction(async (tx) => {
        if (!(await hasAlbum(tx, userId, id))) return undefined;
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
          .limit(limit);
      }),
  };
}
