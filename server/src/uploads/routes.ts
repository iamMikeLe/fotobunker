import { Metadata } from "@tus/utils";
import { NodeRequest } from "srvx/node";
import type { FastifyReply, FastifyRequest } from "fastify";
import { HttpError, authenticatedErrors, ErrorResponse } from "../api/errors.js";
import type { RoutePlugin } from "../api/plugin.js";
import { signedInUser } from "../api/signed-in-user.js";
import { createMediaStore } from "../media/store.js";
import { photoLimitBytes } from "./limits.js";
import { parseUploadMetadata } from "./metadata.js";
import { fitsQuota } from "./quota.js";
import { relayTusResponse } from "./relay.js";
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
import { checkedUploadIds, createTusServer, uploadOwners } from "./tus.js";

const tusContentType = "application/offset+octet-stream";
const tusIdPattern = /^[0-9a-f]{32}$/;
const cleanupIntervalMs = 60 * 60 * 1000;

export const uploadRoutes: RoutePlugin = (app, _options, done) => {
  const { server: tus, unfinishedBytes, removeStaleUploads } = createTusServer(app);
  const mediaStore = createMediaStore(app.database);
  let cleanupTimer: NodeJS.Timeout | undefined;

  // tus reads the chunk itself. Every other body type is refused unread (415), so nothing is
  // buffered before the owner is checked; a request without a body needs no parser.
  app.removeAllContentTypeParsers();
  // The body is left unread here and handed on as an empty string so the binary body schema still validates.
  app.addContentTypeParser(tusContentType, (_request, _payload, parsed) => {
    parsed(null, "");
  });

  /**
   * Removes what tus expires, and the uploads it does not (received in full, never completed). One
   * failing does not skip the other. Failures are logged and never thrown, at start too: a clean-up
   * that cannot run is no reason to refuse to serve.
   */
  async function cleanUp() {
    const results = await Promise.allSettled([
      tus.cleanUpExpiredUploads(),
      removeStaleUploads((uploadId, code) => {
        app.log.warn({ uploadId, code }, "removing a stale upload failed");
      }),
    ]);
    for (const result of results) {
      if (result.status === "rejected") {
        app.log.error({ err: result.reason }, "removing expired uploads failed");
      }
    }
  }

  app.addHook("onReady", async () => {
    await cleanUp();
    cleanupTimer = setInterval(() => {
      void cleanUp();
    }, cleanupIntervalMs);
    cleanupTimer.unref();
  });
  app.addHook("onClose", () => {
    clearInterval(cleanupTimer);
  });

  /** Lets tus handle the request and sends its answer, errors in the error shape. */
  async function handOver(request: FastifyRequest, reply: FastifyReply) {
    const response = await tus.handleWeb(new NodeRequest({ req: request.raw, res: reply.raw }));
    return relayTusResponse(reply, response, (details) => {
      app.log.error({ details }, "upload request failed");
    });
  }

  /** Throws a 404 unless the upload exists and the signed-in user started it. */
  async function requireOwnUpload(request: FastifyRequest, id: string): Promise<void> {
    const upload = tusIdPattern.test(id)
      ? await tus.datastore.getUpload(id).catch(() => undefined)
      : undefined;
    if (upload?.metadata?.["user_id"] !== signedInUser(request).id) {
      throw new HttpError(404, "No such upload");
    }
    checkedUploadIds.set(request.raw, id);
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
      // Concatenation and deferred lengths are not part of the contract.
      if (
        request.headers["upload-concat"] !== undefined ||
        request.headers["upload-defer-length"] !== undefined
      ) {
        throw new HttpError(400, "Upload-Concat and Upload-Defer-Length are not supported");
      }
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
      const { kind } = parseUploadMetadata(raw);
      if (kind === "photo" && declaredBytes > photoLimitBytes) {
        throw new HttpError(413, "The photo is larger than the server accepts");
      }
      const usedBytes = (await mediaStore.usedBytes(user.id)) + (await unfinishedBytes(user.id));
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
        description:
          "Unfinished uploads are removed 24 hours after they were created, and one that arrived in full but could not be completed 24 hours after its last byte. A 404 or 410 answer after the whole file was sent means the upload is gone: call `GET /media/check?sha256=`; when it returns a `mediaId` the file is done, otherwise start the upload again.",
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
      schema: {
        tags: ["uploads"],
        operationId: "uploadChunk",
        summary: "Send the next chunk (tus patch)",
        description:
          "The last chunk is answered only after the server has checked the whole file (size, type and SHA-256) and filed it, which takes longer for large files. A failed check removes the upload (413, 415 or 422); an unexpected server error (500) keeps it, and sending the final offset again with an empty chunk retries the completion.",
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
