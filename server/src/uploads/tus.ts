import { mkdirSync } from "node:fs";
import { join } from "node:path";
import { FileStore } from "@tus/file-store";
import { Server } from "@tus/server";
import type { FastifyInstance } from "fastify";
import { codesByStatus } from "../api/errors.js";
import { enqueueMediaJob } from "../processing/media-jobs.js";
import { createLibraryStore } from "../media/library-store.js";
import { createMediaStore } from "../media/store.js";
import { createUserStore } from "../users/store.js";
import { completeUpload } from "./complete.js";
import { uploadMetadataKeys } from "./metadata.js";
import { errorBody, UploadRejection } from "./rejection.js";
import { removeStaleUploads } from "./stale-uploads.js";

/** Who is creating an upload, by request: set by the route, read when tus creates the upload. */
export const uploadOwners = new WeakMap<object, string>();

/**
 * The upload id a request may touch, by request: set by the route after it checked the owner.
 * tus takes the id from this and never from the URL, so the checked id is the one it uses.
 */
export const checkedUploadIds = new WeakMap<object, string>();

export const uploadsPath = "/api/v1/uploads";

/**
 * Unfinished uploads are removed after this long, counted from their creation. One received in
 * full but never completed is removed after this long too, counted from the arrival of its last byte.
 */
export const uploadExpirationMs = 24 * 60 * 60 * 1000;

/**
 * How long closing the app waits for uploads that are being completed. With the queue's 5 seconds
 * this stays under the 8 seconds the server allows itself, which is under Docker's 10.
 */
const completionWaitMs = 2500;

export interface TusUploads {
  server: Server;
  /** Declared bytes of the user's unfinished uploads, which count towards the quota. */
  unfinishedBytes: (userId: string) => Promise<number>;
  /** Removes the uploads tus does not expire (received in full, never completed; stray files). */
  removeStaleUploads: (onFailed: (id: string, code: string | undefined) => void) => Promise<number>;
}

/** The tus server over the app's storage, database and job queue. */
export function createTusServer(app: FastifyInstance): TusUploads {
  // Unfinished uploads live in the data folder, never the system temp folder, so a full disk
  // shows up where the library is and the files survive a restart.
  const directory = join(app.config.dataDirectory, "uploads");
  mkdirSync(directory, { recursive: true });
  const datastore = new FileStore({
    directory,
    expirationPeriodInMilliseconds: uploadExpirationMs,
  });
  const dependencies = {
    userStore: createUserStore(app.database),
    mediaStore: createMediaStore(app.database),
    library: createLibraryStore(app.database),
    storage: app.storage,
    queueDerivatives: (target: Parameters<typeof enqueueMediaJob>[1]) =>
      enqueueMediaJob(app.jobQueue, target),
    uploadPath: (id: string) => join(directory, id),
    discard: (id: string) => datastore.remove(id),
  };
  // Completions running now. Closing waits for them: a connection that is cut does not stop one,
  // and the database must not close between the file being filed and its row being written.
  const completions = new Set<Promise<string>>();
  app.addHook("preClose", async () => {
    const deadline = Date.now() + completionWaitMs;
    // A completion can start while the others finish: look again until none is left.
    while (completions.size > 0 && Date.now() < deadline) {
      let timer: NodeJS.Timeout | undefined;
      const limit = new Promise<void>((resolve) => {
        timer = setTimeout(resolve, deadline - Date.now());
      });
      await Promise.race([Promise.allSettled([...completions]), limit]);
      clearTimeout(timer);
    }
  });
  const publicUrl = app.config.publicUrl.replace(/\/$/, "");

  const server = new Server({
    path: uploadsPath,
    datastore,
    maxSize: app.config.uploadLimitBytes,
    generateUrl: (_request, { id }) => `${publicUrl}${uploadsPath}/${id}`,
    getFileIdFromRequest: (request) =>
      request.runtime?.node?.req ? checkedUploadIds.get(request.runtime.node.req) : undefined,
    // tus stores the metadata it is given: keep only the checked keys and say who owns the upload.
    onUploadCreate: (request, upload) => {
      const owner = request.runtime?.node?.req
        ? uploadOwners.get(request.runtime.node.req)
        : undefined;
      if (owner === undefined)
        throw new UploadRejection(401, "unauthorized", "Sign in to continue");
      const metadata: Record<string, string | null> = { user_id: owner };
      for (const key of uploadMetadataKeys) {
        const value = upload.metadata?.[key];
        if (value !== undefined) metadata[key] = value;
      }
      return Promise.resolve({ metadata });
    },
    onUploadFinish: async (_request, upload) => {
      const completion = completeUpload(dependencies, upload);
      completions.add(completion);
      try {
        return { headers: { "Media-Id": await completion } };
      } finally {
        completions.delete(completion);
      }
    },
    // Every error answers in the one error shape, as JSON, and never shows internal details.
    onResponseError: (request, error) => {
      if (error instanceof UploadRejection)
        return { status_code: error.status_code, body: error.body };
      const status = "status_code" in error ? error.status_code : 500;
      if (status >= 500 || !("body" in error)) {
        app.log.error({ err: error }, "upload request failed");
        return jsonError(500, "internal_error", "Something went wrong on the server");
      }
      return jsonError(status, codesByStatus[status] ?? "request_failed", error.body.trim());
    },
  });

  return {
    server,
    removeStaleUploads: (onFailed) =>
      removeStaleUploads({ datastore, directory, now: new Date(), onFailed }),
    unfinishedBytes: async (userId) => {
      const now = Date.now();
      let total = 0;
      for (const id of (await datastore.configstore.list?.()) ?? []) {
        const upload = await datastore.getUpload(id).catch(() => undefined);
        const created = upload?.creation_date ? new Date(upload.creation_date).getTime() : now;
        const unfinished = upload?.size !== undefined && upload.offset < upload.size;
        if (
          upload?.metadata?.["user_id"] === userId &&
          unfinished &&
          created + uploadExpirationMs > now
        ) {
          total += upload.size ?? 0;
        }
      }
      return total;
    },
  };
}

function jsonError(status_code: number, code: string, message: string) {
  return { status_code, body: errorBody(code, message) };
}
