import { randomUUID } from "node:crypto";
import { authenticatedErrors, ErrorResponse, HttpError } from "../api/errors.js";
import type { RoutePlugin } from "../api/plugin.js";
import { signedInUser } from "../api/signed-in-user.js";
import { IdParameters, NoContent } from "../api/shared-schemas.js";
import { decodeCursor } from "../media/cursor.js";
import { toPage } from "../media/page.js";
import { MediaPage, PageQuery } from "../media/schemas.js";
import {
  AddAlbumMediaBody,
  Album,
  AlbumList,
  AlbumMediaParameters,
  CreateAlbumBody,
  RemoveAlbumMediaBody,
  UpdateAlbumBody,
} from "./schemas.js";
import { createAlbumStore, type AlbumSummary } from "./store.js";

const defaultPageSize = 50;

function toAlbum(row: AlbumSummary) {
  return {
    id: row.id,
    name: row.name,
    coverMediaId: row.coverMediaId,
    mediaCount: row.mediaCount,
    createdAt: row.createdAt.toISOString(),
  };
}

const noSuchAlbum = () => new HttpError(404, "No such album");

export const albumRoutes: RoutePlugin = (app, _options, done) => {
  const store = createAlbumStore(app.database);
  const findAlbum = async (request: Parameters<typeof signedInUser>[0], id: string) => {
    const album = await store.find(signedInUser(request).id, id);
    if (album === undefined) throw noSuchAlbum();
    return toAlbum(album);
  };

  app.get(
    "/albums",
    {
      schema: {
        tags: ["albums"],
        operationId: "listAlbums",
        summary: "List albums",
        response: { 200: AlbumList, ...authenticatedErrors },
      },
    },
    async (request) => ({
      albums: (await store.list(signedInUser(request).id)).map(toAlbum),
    }),
  );

  app.post(
    "/albums",
    {
      schema: {
        tags: ["albums"],
        operationId: "createAlbum",
        summary: "Create an album",
        body: CreateAlbumBody,
        response: { 201: Album, ...authenticatedErrors },
      },
    },
    async (request, reply) => {
      const id = randomUUID();
      const userId = signedInUser(request).id;
      await store.create({ id, userId, name: request.body.name.trim(), createdAt: new Date() });
      return reply.code(201).send(await findAlbum(request, id));
    },
  );

  app.get(
    "/albums/:id",
    {
      schema: {
        tags: ["albums"],
        operationId: "getAlbum",
        summary: "One album",
        params: IdParameters,
        response: { 200: Album, 404: ErrorResponse, ...authenticatedErrors },
      },
    },
    (request) => findAlbum(request, request.params.id),
  );

  app.patch(
    "/albums/:id",
    {
      schema: {
        tags: ["albums"],
        operationId: "updateAlbum",
        summary: "Rename an album or change its cover",
        params: IdParameters,
        body: UpdateAlbumBody,
        response: { 200: Album, 404: ErrorResponse, ...authenticatedErrors },
      },
    },
    async (request) => {
      const { name, coverMediaId } = request.body;
      const result = await store.update(signedInUser(request).id, request.params.id, {
        name: name?.trim(),
        coverMediaId,
      });
      if (result === "no_album") throw noSuchAlbum();
      if (result === "not_in_album") throw new HttpError(404, "That item is not in the album");
      return findAlbum(request, request.params.id);
    },
  );

  app.delete(
    "/albums/:id",
    {
      schema: {
        tags: ["albums"],
        operationId: "deleteAlbum",
        summary: "Delete an album; its media stays in the library",
        params: IdParameters,
        response: { 204: NoContent, 404: ErrorResponse, ...authenticatedErrors },
      },
    },
    async (request, reply) => {
      if (!(await store.delete(signedInUser(request).id, request.params.id))) throw noSuchAlbum();
      return reply.code(204).send(null);
    },
  );

  app.get(
    "/albums/:id/media",
    {
      schema: {
        tags: ["albums"],
        operationId: "listAlbumMedia",
        summary: "Media in an album, newest first",
        params: IdParameters,
        querystring: PageQuery,
        response: { 200: MediaPage, 404: ErrorResponse, ...authenticatedErrors },
      },
    },
    async (request) => {
      const { before, limit = defaultPageSize } = request.query;
      const rows = await store.listMedia(signedInUser(request).id, request.params.id, {
        before: before === undefined ? undefined : decodeCursor(before),
        limit: limit + 1,
      });
      if (rows === undefined) throw noSuchAlbum();
      return toPage(rows, limit, (row) => row.takenAt);
    },
  );

  app.post(
    "/albums/:id/media",
    {
      schema: {
        tags: ["albums"],
        operationId: "addMediaToAlbum",
        summary: "Add media to an album",
        params: IdParameters,
        body: AddAlbumMediaBody,
        response: { 204: NoContent, 404: ErrorResponse, ...authenticatedErrors },
      },
    },
    async (request, reply) => {
      const result = await store.addMedia(
        signedInUser(request).id,
        request.params.id,
        request.body.mediaIds,
        new Date(),
      );
      if (result === "no_album") throw noSuchAlbum();
      if (result === "no_media") throw new HttpError(404, "No such item");
      return reply.code(204).send(null);
    },
  );

  app.post(
    "/albums/:id/media/remove",
    {
      schema: {
        tags: ["albums"],
        operationId: "removeManyMediaFromAlbum",
        summary: "Remove several items from an album; they stay in the library",
        params: IdParameters,
        body: RemoveAlbumMediaBody,
        response: { 204: NoContent, 404: ErrorResponse, ...authenticatedErrors },
      },
    },
    async (request, reply) => {
      const { mediaIds } = request.body;
      if (!(await store.removeManyMedia(signedInUser(request).id, request.params.id, mediaIds))) {
        throw noSuchAlbum();
      }
      return reply.code(204).send(null);
    },
  );

  app.delete(
    "/albums/:id/media/:mediaId",
    {
      schema: {
        tags: ["albums"],
        operationId: "removeMediaFromAlbum",
        summary: "Remove one item from an album",
        params: AlbumMediaParameters,
        response: { 204: NoContent, 404: ErrorResponse, ...authenticatedErrors },
      },
    },
    async (request, reply) => {
      const { id, mediaId } = request.params;
      if (!(await store.removeMedia(signedInUser(request).id, id, mediaId))) throw noSuchAlbum();
      return reply.code(204).send(null);
    },
  );
  done();
};
