import { authenticatedErrors, ErrorResponse, notImplemented } from "../api/errors.js";
import type { RoutePlugin } from "../api/plugin.js";
import {
  ChunkAccepted,
  ChunkBody,
  ChunkHeaders,
  CreateUploadHeaders,
  OffsetHeaders,
  UploadCreated,
  UploadOffset,
  UploadParameters,
} from "./schemas.js";

const tusContentType = "application/offset+octet-stream";

export const uploadRoutes: RoutePlugin = (app, _options, done) => {
  // The tus server replaces these stubs; until then the chunk body is left unread and
  // handed on as an empty string so the binary body schema still validates.
  app.addContentTypeParser(tusContentType, (_request, _payload, parsed) => {
    parsed(null, "");
  });

  app.post(
    "/uploads",
    {
      schema: {
        tags: ["uploads"],
        operationId: "createUpload",
        summary: "Start a resumable upload (tus creation)",
        headers: CreateUploadHeaders,
        response: { 201: UploadCreated, 413: ErrorResponse, ...authenticatedErrors },
      },
    },
    (_request, reply) => notImplemented(reply),
  );

  app.head(
    "/uploads/:id",
    {
      // The spec leaves HEAD routes out unless a route asks; this is the tus offset request.
      config: { swagger: { exposeHeadRoute: true } },
      schema: {
        tags: ["uploads"],
        operationId: "getUploadOffset",
        summary: "How many bytes of the upload the server has (tus offset)",
        params: UploadParameters,
        headers: OffsetHeaders,
        response: { 200: UploadOffset, 404: ErrorResponse, ...authenticatedErrors },
      },
    },
    (_request, reply) => notImplemented(reply),
  );

  app.patch(
    "/uploads/:id",
    {
      schema: {
        tags: ["uploads"],
        operationId: "uploadChunk",
        summary: "Send the next chunk (tus patch)",
        params: UploadParameters,
        headers: ChunkHeaders,
        consumes: [tusContentType],
        body: ChunkBody,
        response: {
          204: ChunkAccepted,
          404: ErrorResponse,
          409: ErrorResponse,
          ...authenticatedErrors,
        },
      },
    },
    (_request, reply) => notImplemented(reply),
  );
  done();
};
