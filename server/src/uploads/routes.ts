import { Metadata } from "@tus/utils";
import type { FastifyReply, FastifyRequest } from "fastify";
import { HttpError, authenticatedErrors, ErrorResponse } from "../api/errors.js";
import type { RoutePlugin } from "../api/plugin.js";
import { signedInUser } from "../api/signed-in-user.js";
import { createMediaStore } from "../media/store.js";
import { parseUploadMetadata } from "./metadata.js";
import { fitsQuota } from "./quota.js";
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
import { createTusServer, uploadOwners } from "./tus.js";

const tusContentType = "application/offset+octet-stream";
const tusIdPattern = /^[0-9a-f]{32}$/;
const cleanupIntervalMs = 60 * 60 * 1000;

export const uploadRoutes: RoutePlugin = (app, _options, done) => {
  const tus = createTusServer(app);
  const mediaStore = createMediaStore(app.database);
  let cleanupTimer: NodeJS.Timeout | undefined;

  // tus reads the chunk itself: the body is left unread here and handed on as an empty string so
  // the binary body schema still validates.
  app.addContentTypeParser(tusContentType, (_request, _payload, parsed) => {
    parsed(null, "");
  });

  app.addHook("onReady", async () => {
    await tus.cleanUpExpiredUploads();
    cleanupTimer = setInterval(() => {
      tus.cleanUpExpiredUploads().catch((error: unknown) => {
        app.log.error({ err: error }, "removing expired uploads failed");
      });
    }, cleanupIntervalMs);
    cleanupTimer.unref();
  });
  app.addHook("onClose", () => {
    clearInterval(cleanupTimer);
  });

  /** Lets tus answer on the raw response. */
  async function handOver(request: FastifyRequest, reply: FastifyReply) {
    reply.hijack();
    await tus.handle(request.raw, reply.raw);
    return reply;
  }

  /** Throws a 404 unless the upload exists and the signed-in user started it. */
  async function requireOwnUpload(request: FastifyRequest, id: string): Promise<void> {
    const upload = tusIdPattern.test(id)
      ? await tus.datastore.getUpload(id).catch(() => undefined)
      : undefined;
    if (upload?.metadata?.["user_id"] !== signedInUser(request).id) {
      throw new HttpError(404, "No such upload");
    }
  }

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
    async (request, reply) => {
      const user = signedInUser(request);
      const declaredBytes = Number(request.headers["upload-length"]);
      if (declaredBytes > app.config.uploadLimitBytes) {
        throw new HttpError(413, "The file is larger than the server accepts");
      }
      let raw: Record<string, string | null>;
      try {
        raw = Metadata.parse(request.headers["upload-metadata"]);
      } catch {
        throw new HttpError(400, "Upload-Metadata is not valid tus metadata");
      }
      parseUploadMetadata(raw);
      const usedBytes = await mediaStore.usedBytes(user.id);
      if (!fitsQuota({ quotaBytes: user.quotaBytes, usedBytes, incomingBytes: declaredBytes })) {
        throw new HttpError(413, "The file does not fit in your quota");
      }
      uploadOwners.set(request.raw, user.id);
      return handOver(request, reply);
    },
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
    async (request, reply) => {
      await requireOwnUpload(request, request.params.id);
      return handOver(request, reply);
    },
  );

  app.patch(
    "/uploads/:id",
    {
      // A chunk is read by tus, not by Fastify, so Fastify's 1 MB body limit must not apply.
      bodyLimit: app.config.uploadLimitBytes,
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
          413: ErrorResponse,
          415: ErrorResponse,
          422: ErrorResponse,
          ...authenticatedErrors,
        },
      },
    },
    async (request, reply) => {
      await requireOwnUpload(request, request.params.id);
      return handOver(request, reply);
    },
  );
  done();
};
