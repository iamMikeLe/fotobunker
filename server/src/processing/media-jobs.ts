import { createWriteStream } from "node:fs";
import { mkdir, mkdtemp, rm } from "node:fs/promises";
import { join } from "node:path";
import { Readable } from "node:stream";
import { pipeline } from "node:stream/promises";
import { Type, type Static } from "typebox";
import { Value } from "typebox/value";
import type { Job } from "../database/types.js";
import { mediaIdPattern } from "../storage/paths.js";
import type { Storage } from "../storage/storage.js";
import { decodeHeif, isHeifFamily } from "./heic.js";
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

/** The job types that make a media item's thumbnail and preview. */
export const derivativeJobTypes = Object.values(jobTypes);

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

/**
 * The handlers for the queue: one per job type. ffmpeg and sharp read a file: a storage on a local
 * disk gives its path, and any other driver's file is copied below `temporaryDirectory` first.
 * `mediaExists` lets a job for an item that was removed meanwhile finish without leaving cache files.
 */
export function createMediaHandlers(
  storage: Storage,
  temporaryDirectory: string,
  mediaExists: (mediaId: string) => Promise<boolean> = () => Promise.resolve(true),
): Record<string, JobHandler> {
  const handle =
    (kind: MediaKind): JobHandler =>
    async (job, signal) => {
      const { mediaId, sourceKey } = readPayload(job);
      if (!(await mediaExists(mediaId))) return;
      const { thumbnail, preview } = await withLocalFile(sourceKey, signal, async (path) =>
        makeDerivatives(await readPicture(kind, path, signal)),
      );
      const keys = cacheKeys(mediaId);
      await storage.write(keys.preview, Readable.from([preview]));
      await storage.write(keys.thumbnail, Readable.from([thumbnail]));
      // Removed while the files were being made: take them away again.
      if (!(await mediaExists(mediaId))) {
        await storage.delete(keys.preview);
        await storage.delete(keys.thumbnail);
      }
    };
  /** What sharp reads: the photo itself, or for a HEIC or AVIF photo or a video, a picture ffmpeg made of it. */
  async function readPicture(kind: MediaKind, path: string, signal: AbortSignal) {
    if (kind === "video") return grabPoster(path, temporaryDirectory, signal);
    return (await isHeifFamily(path)) ? decodeHeif(path, temporaryDirectory, signal) : path;
  }
  async function withLocalFile<Result>(
    sourceKey: string,
    signal: AbortSignal,
    use: (path: string) => Promise<Result>,
  ): Promise<Result> {
    if (storage.localPath) return use(await storage.localPath(sourceKey));
    await mkdir(temporaryDirectory, { recursive: true });
    const folder = await mkdtemp(join(temporaryDirectory, "copy-"));
    try {
      const copyPath = join(folder, "original");
      await pipeline(await storage.read(sourceKey), createWriteStream(copyPath), { signal });
      return await use(copyPath);
    } finally {
      await rm(folder, { recursive: true, force: true });
    }
  }

  return { [jobTypes.photo]: handle("photo"), [jobTypes.video]: handle("video") };
}

function readPayload(job: Job) {
  if (!Value.Check(payloadSchema, job.payload)) throw new Error("Invalid job payload");
  return job.payload;
}
