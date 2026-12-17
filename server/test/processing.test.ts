import { copyFile, mkdir, readFile, rm } from "node:fs/promises";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import sharp from "sharp";
import { afterEach, describe, expect, it } from "vitest";
import { createJobQueue } from "../src/processing/queue.js";
import { createMediaHandlers, enqueueMediaJob } from "../src/processing/media-jobs.js";
import { createJobStore } from "../src/processing/store.js";
import { createLocalDiskStorage } from "../src/storage/local-disk.js";
import { createTestApp, type TestApp } from "./helpers/app.js";

const samples = join(dirname(fileURLToPath(import.meta.url)), "../../samples");
let testApp: TestApp | undefined;

afterEach(async () => {
  await testApp?.close();
  testApp = undefined;
});

async function waitForJob(app: TestApp, id: string) {
  const store = createJobStore(app.app.database);
  const deadline = Date.now() + 60_000;
  for (;;) {
    const job = await store.find(id);
    if (job && (job.status === "done" || job.status === "failed")) return job;
    if (Date.now() > deadline) throw new Error(`job ${id} did not finish`);
    await new Promise((resolve) => setTimeout(resolve, 100));
  }
}

async function runSample(sample: string, kind: "photo" | "video") {
  testApp = await createTestApp();
  await testApp.app.ready();
  const sourceKey = `library/alice/2026/01/${sample}`;
  await mkdir(join(testApp.dataDirectory, "library/alice/2026/01"), { recursive: true });
  await copyFile(join(samples, sample), join(testApp.dataDirectory, sourceKey));
  const id = await enqueueMediaJob(testApp.app.jobQueue, { mediaId: "m1", sourceKey, kind });
  const job = await waitForJob(testApp, id);
  const read = async (name: string) =>
    sharp(await readFile(join(testApp!.dataDirectory, `cache/m1/${name}.webp`))).metadata();
  return { job, thumb: await read("thumb"), preview: await read("preview") };
}

describe("media jobs", () => {
  it("makes a thumbnail and a preview of a photo", async () => {
    const { job, thumb, preview } = await runSample("photo-sdr.jpg", "photo");
    expect(job.status).toBe("done");
    expect(thumb).toMatchObject({ format: "webp", width: 400, height: 300 });
    expect(preview).toMatchObject({ format: "webp", width: 2048, height: 1536 });
  });

  it("makes upright images of a video that is rotated by metadata", async () => {
    const { job, thumb, preview } = await runSample("video-portrait.mp4", "video");
    expect(job.status).toBe("done");
    expect(thumb.height).toBe(400);
    expect(thumb.width).toBe(225);
    expect(preview).toMatchObject({ width: 1080, height: 1920 });
  });

  it("makes a poster of an HDR video that is not washed out", async () => {
    const { job, thumb } = await runSample("video-4k60-hdr.mp4", "video");
    expect(job.status).toBe("done");
    expect(thumb).toMatchObject({ width: 400, height: 225 });
    const stats = await sharp(
      await readFile(join(testApp!.dataDirectory, "cache/m1/thumb.webp")),
    ).stats();
    // A test pattern with a wide range of tones; raw HLG shown as SDR would sit in the bright half.
    const mean = stats.channels.reduce((sum, channel) => sum + channel.mean, 0) / 3;
    expect(mean).toBeLessThan(170);
  });

  it("ends a corrupt file as a failed job with its error saved", async () => {
    testApp = await createTestApp();
    await testApp.app.ready();
    await mkdir(join(testApp.dataDirectory, "library/alice"), { recursive: true });
    await copyFile(
      join(dirname(fileURLToPath(import.meta.url)), "../package.json"),
      join(testApp.dataDirectory, "library/alice/broken.jpg"),
    );
    const storage = createLocalDiskStorage(testApp.dataDirectory);
    const queue = createJobQueue({
      database: testApp.app.database,
      handlers: createMediaHandlers(storage),
      retryPolicy: { maxAttempts: 2, baseDelayMs: 0, maxDelayMs: 0 },
      pollIntervalMs: 20,
    });
    await queue.start();
    const id = await enqueueMediaJob(queue, {
      mediaId: "bad",
      sourceKey: "library/alice/broken.jpg",
      kind: "photo",
    });
    const job = await waitForJob(testApp, id);
    await queue.stop();
    expect(job).toMatchObject({ status: "failed", attempts: 2 });
    expect(job.error).toBeTruthy();
    expect(await storage.stat("cache/bad/thumb.webp")).toBeUndefined();
  });

  it("rebuilds a cache file that went missing", async () => {
    const { job } = await runSample("photo-sdr.jpg", "photo");
    expect(job.status).toBe("done");
    await rm(join(testApp!.dataDirectory, "cache/m1/thumb.webp"));
    const storage = createLocalDiskStorage(testApp!.dataDirectory);
    const { enqueueMissingMediaJob } = await import("../src/processing/media-jobs.js");
    const target = {
      mediaId: "m1",
      sourceKey: "library/alice/2026/01/photo-sdr.jpg",
      kind: "photo",
    } as const;
    const id = await enqueueMissingMediaJob(testApp!.app.jobQueue, storage, target);
    expect(id).toBeDefined();
    await waitForJob(testApp!, id ?? "");
    expect(await storage.stat("cache/m1/thumb.webp")).toBeDefined();
    expect(await enqueueMissingMediaJob(testApp!.app.jobQueue, storage, target)).toBeUndefined();
  });
});
