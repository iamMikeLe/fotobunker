import { authenticatedErrors, ErrorResponse, HttpError } from "../api/errors.js";
import type { RoutePlugin } from "../api/plugin.js";
import { signedInUser } from "../api/signed-in-user.js";
import { NoContent } from "../api/shared-schemas.js";
import { decodeCursor } from "./cursor.js";
import { toMediaItem } from "./item.js";
import { toPage } from "./page.js";
import { createLibraryStore } from "./library-store.js";
import { retainedSince } from "./trash.js";
import { createMediaStore } from "./store.js";
import {
  CheckQuery,
  MediaCheck,
  MediaItem,
  MediaPage,
  MediaParameters,
  MoveToTrashBody,
  PageQuery,
} from "./schemas.js";

const defaultPageSize = 50;

export const mediaRoutes: RoutePlugin = (app, _options, done) => {
  const store = createMediaStore(app.database);
  const library = createLibraryStore(app.database);

  app.get(
    "/media/check",
    {
      schema: {
        tags: ["media"],
        operationId: "checkMedia",
        summary: "Skip the upload when this user already has this file, or a smaller copy of it",
        querystring: CheckQuery,
        response: { 200: MediaCheck, ...authenticatedErrors },
      },
    },
    async (request) => ({
      mediaId: (await store.findIdByHash(signedInUser(request).id, request.query.sha256)) ?? null,
    }),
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
    async (request) => {
      const { before, limit = defaultPageSize } = request.query;
      const rows = await library.listTimeline(signedInUser(request).id, {
        before: before === undefined ? undefined : decodeCursor(before),
        limit: limit + 1,
      });
      return toPage(rows, limit, (row) => row.takenAt);
    },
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
    async (request) => {
      const { before, limit = defaultPageSize } = request.query;
      const rows = await library.listTrash(signedInUser(request).id, {
        before: before === undefined ? undefined : decodeCursor(before),
        limit: limit + 1,
        retainedSince: retainedSince(new Date()),
      });
      return toPage(rows, limit, (row) => row.deletedAt ?? row.takenAt);
    },
  );

  app.post(
    "/media/trash",
    {
      schema: {
        tags: ["media"],
        operationId: "moveMediaToTrash",
        summary:
          "Move several items to the trash; ids that are unknown, not yours or already there are skipped",
        body: MoveToTrashBody,
        response: { 204: NoContent, ...authenticatedErrors },
      },
    },
    async (request, reply) => {
      await library.moveManyToTrash(signedInUser(request).id, request.body.mediaIds, new Date());
      return reply.code(204).send(null);
    },
  );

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
    async (request, reply) => {
      const found = await library.moveToTrash(
        signedInUser(request).id,
        request.params.id,
        new Date(),
      );
      if (!found) throw new HttpError(404, "No such item");
      return reply.code(204).send(null);
    },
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
    async (request) => {
      const restored = await library.restore(
        signedInUser(request).id,
        request.params.id,
        retainedSince(new Date()),
      );
      if (restored === undefined) throw new HttpError(404, "No such item");
      return toMediaItem(restored);
    },
  );
  done();
};
