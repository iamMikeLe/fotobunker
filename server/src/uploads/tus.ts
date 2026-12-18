import { mkdirSync } from "node:fs";
import { join } from "node:path";
import { FileStore } from "@tus/file-store";
import { Server } from "@tus/server";
import type { FastifyInstance } from "fastify";
import { enqueueMediaJob } from "../processing/media-jobs.js";
import { createMediaStore } from "../media/store.js";
import { createUserStore } from "../users/store.js";
import { completeUpload, UploadRejection } from "./complete.js";
import { uploadMetadataKeys } from "./metadata.js";

/** Who is creating an upload, by request: set by the route, read when tus creates the upload. */
export const uploadOwners = new WeakMap<object, string>();

export const uploadsPath = "/api/v1/uploads";

/** Unfinished uploads are removed after this long. */
export const uploadExpirationMs = 24 * 60 * 60 * 1000;

/** The tus server over the app's storage, database and job queue. */
export function createTusServer(app: FastifyInstance): Server {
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
    storage: app.storage,
    queueDerivatives: (target: Parameters<typeof enqueueMediaJob>[1]) =>
      enqueueMediaJob(app.jobQueue, target),
    uploadPath: (id: string) => join(directory, id),
    discard: (id: string) => datastore.remove(id),
  };
  const publicUrl = app.config.publicUrl.replace(/\/$/, "");

  return new Server({
    path: uploadsPath,
    datastore,
    maxSize: app.config.uploadLimitBytes,
    generateUrl: (_request, { id }) => `${publicUrl}${uploadsPath}/${id}`,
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
    onUploadFinish: async (_request, upload) => ({
      headers: { "Media-Id": await completeUpload(dependencies, upload) },
    }),
  });
}
