import { extname } from "node:path";
import type { FastifyReply, FastifyRequest, FastifySchema } from "fastify";
import type { Static } from "typebox";
import { authenticatedErrors, ErrorResponse, HttpError } from "../api/errors.js";
import type { RoutePlugin } from "../api/plugin.js";
import { NoContent } from "../api/shared-schemas.js";
import { signedInUser } from "../api/signed-in-user.js";
import type { Media } from "../database/types.js";
import { createLibraryStore } from "../media/library-store.js";
import { binaryResponse, MediaParameters, RangeHeaders } from "../media/schemas.js";
import { cacheKeys, derivativeJobTypes, enqueueMissingMediaJob } from "../processing/media-jobs.js";
import { createJobStore } from "../processing/store.js";
import { sendStoredFile } from "./send-file.js";

const retryAfterSeconds = 5;

const variants = [
  { name: "thumb", operationId: "getMediaThumbnail", summary: "Thumbnail" },
  { name: "preview", operationId: "getMediaPreview", summary: "Screen-size preview" },
] as const;

type FileRequest = FastifyRequest<{ Params: Static<typeof MediaParameters> }>;
type FileRouteSchema = FastifySchema & {
  tags: string[];
  params: typeof MediaParameters;
  headers: typeof RangeHeaders;
};

const notModified = { 304: NoContent } as const;
const notSatisfiable = { 416: ErrorResponse } as const;
const rangeNotes =
  " Send the bearer token as a header. Answers `ETag` and `Cache-Control: private`; `If-None-Match` gets 304. One byte range (`bytes=0-99`, `bytes=100-`, `bytes=-100`) gets 206, an unsatisfiable range 416 with `Content-Range: bytes */size`; several ranges are ignored and the whole file is sent. `If-Range` takes the ETag.";

export const streamingRoutes: RoutePlugin = (app, _options, done) => {
  const library = createLibraryStore(app.database);
  const jobs = createJobStore(app.database);

  /** The GET route with the contract, and a hidden HEAD route: the one Fastify would make reads the whole file. */
  function serve(
    url: string,
    schema: FileRouteSchema,
    handler: (request: FileRequest, reply: FastifyReply) => Promise<FastifyReply>,
  ): void {
    app.route({ method: "GET", url, exposeHeadRoute: false, schema, handler });
    app.route({
      method: "HEAD",
      url,
      schema: { tags: schema.tags, params: schema.params, headers: schema.headers, hide: true },
      handler,
    });
  }

  async function ownedMedia(userId: string, id: string): Promise<Media> {
    const item = await library.find(userId, id);
    if (item === undefined) throw new HttpError(404, "No such item");
    return item;
  }

  /**
   * Says why a thumbnail or preview is missing and starts a rebuild when that makes sense: not for
   * the trash, not while a job for the item is queued or running, and not after a job failed.
   */
  async function explainMissing(item: Media, label: string, reply: FastifyReply) {
    if (item.deletedAt !== null)
      throw new HttpError(404, `The ${label} is not available in the trash`);
    const state = await jobs.mediaJobState(item.id, derivativeJobTypes);
    if (state === "failed") {
      return reply.code(404).send({
        code: "derivative_failed",
        message: `The ${label} could not be made from this file`,
      });
    }
    if (state === "none") {
      await enqueueMissingMediaJob(app.jobQueue, app.storage, {
        mediaId: item.id,
        sourceKey: item.path,
        kind: item.kind,
      });
    }
    return reply
      .code(404)
      .header("retry-after", retryAfterSeconds)
      .send({
        code: "derivative_not_ready",
        message: `The ${label} is being made; try again in a few seconds`,
      });
  }

  for (const { name, operationId, summary } of variants) {
    const label = name === "thumb" ? "thumbnail" : "preview";
    serve(
      `/media/:id/${name}`,
      {
        tags: ["media"],
        operationId,
        summary,
        description: `${summary} as WebP. Answers 404 with code \`derivative_not_ready\` and \`Retry-After\` while it is being rebuilt: ask again after a few seconds. Code \`derivative_failed\` (no \`Retry-After\`) means the rebuild failed and asking again will not help.${rangeNotes}`,
        params: MediaParameters,
        headers: RangeHeaders,
        response: {
          200: binaryResponse(summary, "image/webp"),
          206: binaryResponse("Part of the file, for a range request", "image/webp"),
          ...notModified,
          404: ErrorResponse,
          ...notSatisfiable,
          ...authenticatedErrors,
        },
      },
      async (request, reply) => {
        const item = await ownedMedia(signedInUser(request).id, request.params.id);
        const key = cacheKeys(item.id)[label];
        const found = await app.storage.stat(key);
        if (found === undefined) {
          return explainMissing(item, label, reply);
        }
        return sendStoredFile(app.storage, request, reply, {
          key,
          bytes: found.bytes,
          contentType: "image/webp",
          etag: `"${item.sha256.slice(0, 32)}-${name}-${found.bytes.toString(16)}"`,
        });
      },
    );
  }

  serve(
    "/media/:id/file",
    {
      tags: ["media"],
      operationId: "getMediaFile",
      summary: "The full file; videos support HTTP range requests",
      description: `The stored photo or video, with the type it was saved with.${rangeNotes}`,
      params: MediaParameters,
      headers: RangeHeaders,
      response: {
        200: binaryResponse("The full file", "image/*", "video/*"),
        206: binaryResponse("Part of the file, for a range request", "image/*", "video/*"),
        ...notModified,
        404: ErrorResponse,
        ...notSatisfiable,
        ...authenticatedErrors,
      },
    },
    async (request, reply) => {
      const item = await ownedMedia(signedInUser(request).id, request.params.id);
      const found = await app.storage.stat(item.path);
      if (found === undefined) throw new HttpError(404, "The file is missing from storage");
      return sendStoredFile(app.storage, request, reply, {
        key: item.path,
        bytes: found.bytes,
        contentType: item.mime,
        etag: `"${item.sha256}"`,
        // Built from the id and the stored extension, never from a name the client sent.
        disposition: `inline; filename="${item.id}${extname(item.path)}"`,
      });
    },
  );
  done();
};
