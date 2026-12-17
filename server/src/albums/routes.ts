import { authenticatedErrors, ErrorResponse, notImplemented } from "../api/errors.js";
import type { RoutePlugin } from "../api/plugin.js";
import { IdParameters, NoContent } from "../api/shared-schemas.js";
import { MediaPage, PageQuery } from "../media/schemas.js";
import {
  AddAlbumMediaBody,
  Album,
  AlbumList,
  AlbumMediaParameters,
  CreateAlbumBody,
  UpdateAlbumBody,
} from "./schemas.js";

export const albumRoutes: RoutePlugin = (app, _options, done) => {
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
    (_request, reply) => notImplemented(reply),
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
    (_request, reply) => notImplemented(reply),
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
    (_request, reply) => notImplemented(reply),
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
    (_request, reply) => notImplemented(reply),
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
    (_request, reply) => notImplemented(reply),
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
    (_request, reply) => notImplemented(reply),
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
    (_request, reply) => notImplemented(reply),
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
    (_request, reply) => notImplemented(reply),
  );
  done();
};
