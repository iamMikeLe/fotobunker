import { authenticatedErrors, ErrorResponse, notImplemented } from "../api/errors.js";
import type { RoutePlugin } from "../api/plugin.js";
import { NoContent } from "../api/shared-schemas.js";
import {
  binaryResponse,
  CheckQuery,
  MediaItem,
  MediaPage,
  MediaParameters,
  PageQuery,
  RangeHeaders,
} from "./schemas.js";

export const mediaRoutes: RoutePlugin = (app, _options, done) => {
  app.head(
    "/media/check",
    {
      schema: {
        tags: ["media"],
        operationId: "checkMedia",
        summary: "Answers 200 when this user already has a file with this checksum, 404 when not",
        querystring: CheckQuery,
        response: {
          200: NoContent,
          404: NoContent,
          400: ErrorResponse,
          401: ErrorResponse,
          501: ErrorResponse,
        },
      },
    },
    (_request, reply) => notImplemented(reply),
  );

  app.get(
    "/media",
    {
      schema: {
        tags: ["media"],
        operationId: "listMedia",
        summary: "Timeline page, newest first",
        querystring: PageQuery,
        response: { 200: MediaPage, ...authenticatedErrors },
      },
    },
    (_request, reply) => notImplemented(reply),
  );

  app.get(
    "/media/trash",
    {
      schema: {
        tags: ["media"],
        operationId: "listTrash",
        summary: "Items in the trash, most recently deleted first",
        querystring: PageQuery,
        response: { 200: MediaPage, ...authenticatedErrors },
      },
    },
    (_request, reply) => notImplemented(reply),
  );

  for (const [name, operationId, summary, contentTypes] of [
    ["thumb", "getMediaThumbnail", "Thumbnail", ["image/webp"]],
    ["preview", "getMediaPreview", "Screen-size preview", ["image/webp"]],
    [
      "file",
      "getMediaFile",
      "The full file; videos support HTTP range requests",
      ["image/*", "video/*"],
    ],
  ] as const) {
    app.get(
      `/media/:id/${name}`,
      {
        schema: {
          tags: ["media"],
          operationId,
          summary,
          params: MediaParameters,
          headers: RangeHeaders,
          response: {
            200: binaryResponse(summary, ...contentTypes),
            206: binaryResponse("Part of the file, for a range request", ...contentTypes),
            404: ErrorResponse,
            ...authenticatedErrors,
          },
        },
      },
      (_request, reply) => notImplemented(reply),
    );
  }

  app.delete(
    "/media/:id",
    {
      schema: {
        tags: ["media"],
        operationId: "deleteMedia",
        summary: "Move to the trash, where it stays for 30 days",
        params: MediaParameters,
        response: { 204: NoContent, 404: ErrorResponse, ...authenticatedErrors },
      },
    },
    (_request, reply) => notImplemented(reply),
  );

  app.post(
    "/media/:id/restore",
    {
      schema: {
        tags: ["media"],
        operationId: "restoreMedia",
        summary: "Bring an item back from the trash",
        params: MediaParameters,
        response: { 200: MediaItem, 404: ErrorResponse, ...authenticatedErrors },
      },
    },
    (_request, reply) => notImplemented(reply),
  );
  done();
};
