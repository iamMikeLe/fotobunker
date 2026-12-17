import { Readable } from "node:stream";
import { buffer } from "node:stream/consumers";
import { Type, type Static } from "typebox";
import { Value } from "typebox/value";
import type { Job } from "../database/types.js";
import { mediaIdPattern } from "../storage/paths.js";
import type { Storage } from "../storage/storage.js";
import { makeDerivatives } from "./images.js";
import type { JobHandler, JobQueue } from "./queue.js";
import { grabPoster } from "./video.js";

export type MediaKind = "photo" | "video";

const jobTypes: Record<MediaKind, string> = {
  photo: "photo-derivatives",
  video: "video-derivatives",
};

const payloadSchema = Type.Object({
  mediaId: Type.String({ pattern: mediaIdPattern.source }),
  /** The storage key of the original, such as `library/<username>/...`. */
  sourceKey: Type.String({ minLength: 1 }),
});

export interface MediaJobTarget extends Static<typeof payloadSchema> {
  kind: MediaKind;
}

/** Where the thumbnail and the preview of a media item are kept; rebuildable at any time. */
export function cacheKeys(mediaId: string) {
  return { thumbnail: `cache/${mediaId}/thumb.webp`, preview: `cache/${mediaId}/preview.webp` };
}

/** Queues the thumbnail and preview (and for a video, the poster frame) for a media item. */
export function enqueueMediaJob(queue: JobQueue, target: MediaJobTarget): Promise<string> {
  const { kind, ...payload } = target;
  return queue.enqueue(jobTypes[kind], payload);
}

/** Queues a new job when the thumbnail or the preview is gone; resolves to the job id, or nothing. */
export async function enqueueMissingMediaJob(
  queue: JobQueue,
  storage: Storage,
  target: MediaJobTarget,
): Promise<string | undefined> {
  const keys = cacheKeys(target.mediaId);
  const found = await Promise.all([storage.stat(keys.thumbnail), storage.stat(keys.preview)]);
  return found.every((file) => file !== undefined) ? undefined : enqueueMediaJob(queue, target);
}

/** The handlers for the queue: one per job type. */
export function createMediaHandlers(storage: Storage): Record<string, JobHandler> {
  const handle =
    (kind: MediaKind): JobHandler =>
    async (job, signal) => {
      const { mediaId, sourceKey } = readPayload(job);
      const original = await storage.read(sourceKey);
      const image = kind === "photo" ? await buffer(original) : await grabPoster(original, signal);
      const { thumbnail, preview } = await makeDerivatives(image);
      const keys = cacheKeys(mediaId);
      await storage.write(keys.preview, Readable.from([preview]));
      await storage.write(keys.thumbnail, Readable.from([thumbnail]));
    };
  return { [jobTypes.photo]: handle("photo"), [jobTypes.video]: handle("video") };
}

function readPayload(job: Job) {
  if (!Value.Check(payloadSchema, job.payload)) throw new Error("Invalid job payload");
  return job.payload;
}
