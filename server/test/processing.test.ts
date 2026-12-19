import { copyFile, mkdir, readdir, readFile, rm, writeFile } from "node:fs/promises";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import sharp from "sharp";
import { afterEach, describe, expect, it } from "vitest";
import { makeDerivatives } from "../src/processing/images.js";
import { createJobQueue } from "../src/processing/queue.js";
import {
  createMediaHandlers,
  enqueueMediaJob,
  enqueueMissingMediaJob,
} from "../src/processing/media-jobs.js";
import { createJobStore } from "../src/processing/store.js";
import { createLocalDiskStorage } from "../src/storage/local-disk.js";
import type { Storage } from "../src/storage/storage.js";
import { createTestApp, type TestApp } from "./helpers/app.js";
import { addUser, seedMedia } from "./helpers/library.js";

const samples = join(dirname(fileURLToPath(import.meta.url)), "../../samples");
const openApps: TestApp[] = [];

afterEach(async () => {
  await Promise.all(openApps.splice(0).map((openApp) => openApp.close()));
});

async function startApp() {
  const started = await createTestApp();
  openApps.push(started);
  await started.app.ready();
  return started;
}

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

/** The app's job handlers only write cache files for media that has a row. */
async function addMediaRow(testApp: TestApp, mediaId: string) {
  await seedMedia(testApp.app, await addUser(testApp.app, `user-${mediaId}`), { id: mediaId });
}

async function runSample(sample: string, kind: "photo" | "video") {
  const testApp = await startApp();
  const sourceKey = `library/alice/2026/01/${sample}`;
  await mkdir(join(testApp.dataDirectory, "library/alice/2026/01"), { recursive: true });
  await copyFile(join(samples, sample), join(testApp.dataDirectory, sourceKey));
  await addMediaRow(testApp, "m1");
  const id = await enqueueMediaJob(testApp.app.jobQueue, { mediaId: "m1", sourceKey, kind });
  const job = await waitForJob(testApp, id);
  const read = (name: string) => readFile(join(testApp.dataDirectory, `cache/m1/${name}.webp`));
  return {
    testApp,
    job,
    thumb: await sharp(await read("thumb")).metadata(),
    preview: await sharp(await read("preview")).metadata(),
  };
}

function runPhotoJob(
  handlers: ReturnType<typeof createMediaHandlers>,
  mediaId: string,
  sourceKey: string,
) {
  return handlers["photo-derivatives"]?.(
    {
      id: mediaId,
      type: "photo-derivatives",
      payload: { mediaId, sourceKey },
      status: "running",
      attempts: 1,
      runAfter: new Date(),
      error: null,
    },
    new AbortController().signal,
  );
}

// Tone mapping a 4K clip on a slow CI machine takes a few seconds
describe("media jobs", { timeout: 60_000 }, () => {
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

  it("makes a poster of a 10-bit HLG video, tone mapped to SDR", async () => {
    const { job, thumb } = await runSample("video-4k60-hdr.mp4", "video");
    expect(job.status).toBe("done");
    expect(thumb).toMatchObject({ width: 400, height: 225 });
  });

  it("turns a photo with EXIF orientation 6 into a portrait thumbnail", async () => {
    const testApp = await startApp();
    const rotated = await sharp({
      create: { width: 600, height: 300, channels: 3, background: "#336699" },
    })
      .jpeg()
      .withMetadata({ orientation: 6 })
      .toBuffer();
    await mkdir(join(testApp.dataDirectory, "library/alice"), { recursive: true });
    await writeFile(join(testApp.dataDirectory, "library/alice/rotated.jpg"), rotated);
    await addMediaRow(testApp, "r1");
    const id = await enqueueMediaJob(testApp.app.jobQueue, {
      mediaId: "r1",
      sourceKey: "library/alice/rotated.jpg",
      kind: "photo",
    });
    expect((await waitForJob(testApp, id)).status).toBe("done");
    const thumb = await sharp(join(testApp.dataDirectory, "cache/r1/thumb.webp")).metadata();
    expect(thumb).toMatchObject({ width: 200, height: 400 });
  });

  it("ends a corrupt file as a failed job with its error saved", async () => {
    const testApp = await startApp();
    await mkdir(join(testApp.dataDirectory, "library/alice"), { recursive: true });
    await copyFile(
      join(dirname(fileURLToPath(import.meta.url)), "../package.json"),
      join(testApp.dataDirectory, "library/alice/broken.jpg"),
    );
    const storage = createLocalDiskStorage(testApp.dataDirectory);
    const queue = createJobQueue({
      database: testApp.app.database,
      handlers: createMediaHandlers(storage, join(testApp.dataDirectory, "cache/.tmp")),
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

  it("makes thumbnails of PNG and WebP photos", async () => {
    const testApp = await startApp();
    const picture = sharp({
      create: { width: 800, height: 400, channels: 3, background: "#996633" },
    });
    await mkdir(join(testApp.dataDirectory, "library/alice"), { recursive: true });
    for (const [mediaId, name, bytes] of [
      ["png1", "flat.png", await picture.clone().png().toBuffer()],
      ["webp1", "flat.webp", await picture.clone().webp().toBuffer()],
    ] as const) {
      await writeFile(join(testApp.dataDirectory, "library/alice", name), bytes);
      await addMediaRow(testApp, mediaId);
      const id = await enqueueMediaJob(testApp.app.jobQueue, {
        mediaId,
        sourceKey: `library/alice/${name}`,
        kind: "photo",
      });
      expect((await waitForJob(testApp, id)).status).toBe("done");
      const thumb = await sharp(
        join(testApp.dataDirectory, `cache/${mediaId}/thumb.webp`),
      ).metadata();
      expect(thumb).toMatchObject({ width: 400, height: 200 });
    }
  });

  it("fails a file with a JPEG header and garbage, and the next job still works", async () => {
    const testApp = await startApp();
    await mkdir(join(testApp.dataDirectory, "library/alice"), { recursive: true });
    const garbage = Buffer.concat([
      Buffer.from([0xff, 0xd8, 0xff, 0xe0]),
      Buffer.alloc(5 * 1024 * 1024, 7),
    ]);
    await writeFile(join(testApp.dataDirectory, "library/alice/garbage.jpg"), garbage);
    await copyFile(
      join(samples, "photo-sdr.jpg"),
      join(testApp.dataDirectory, "library/alice/good.jpg"),
    );
    const storage = createLocalDiskStorage(testApp.dataDirectory);
    const handlers = createMediaHandlers(storage, join(testApp.dataDirectory, "cache/.tmp"));
    const run = (mediaId: string, sourceKey: string) =>
      handlers["photo-derivatives"]?.(
        {
          id: mediaId,
          type: "photo-derivatives",
          payload: { mediaId, sourceKey },
          status: "running",
          attempts: 1,
          runAfter: new Date(),
          error: null,
        },
        new AbortController().signal,
      );
    await expect(run("garbage", "library/alice/garbage.jpg")).rejects.toThrow();
    await expect(run("good", "library/alice/good.jpg")).resolves.toBeUndefined();
    expect(await storage.stat("cache/garbage/thumb.webp")).toBeUndefined();
    expect(await storage.stat("cache/good/thumb.webp")).toBeDefined();
  });

  it("fails a cut-off AVIF or HEIF file, and the next job still works", async () => {
    const testApp = await startApp();
    await mkdir(join(testApp.dataDirectory, "library/alice"), { recursive: true });
    const avif = await sharp({
      create: { width: 16, height: 16, channels: 3, background: "#336699" },
    })
      .avif()
      .toBuffer();
    avif.write("mif1", 8, "latin1"); // the brand the type check lets through as a photo
    // Whole files of these types are decoded by ffmpeg (test/heic.test.ts); this one is cut off.
    await writeFile(join(testApp.dataDirectory, "library/alice/odd.heic"), avif.subarray(0, 100));
    await copyFile(
      join(samples, "photo-sdr.jpg"),
      join(testApp.dataDirectory, "library/alice/ok.jpg"),
    );
    const storage = createLocalDiskStorage(testApp.dataDirectory);
    const handlers = createMediaHandlers(storage, join(testApp.dataDirectory, "cache/.tmp"));
    await expect(runPhotoJob(handlers, "odd", "library/alice/odd.heic")).rejects.toThrow();
    await expect(runPhotoJob(handlers, "ok", "library/alice/ok.jpg")).resolves.toBeUndefined();
    expect(await storage.stat("cache/odd/thumb.webp")).toBeUndefined();
  });

  it("does not let sharp decode a whole AVIF itself: only ffmpeg reads these formats", async () => {
    const avif = await sharp({
      create: { width: 16, height: 16, channels: 3, background: "#336699" },
    })
      .avif()
      .toBuffer();
    await expect(makeDerivatives(avif)).rejects.toThrow();
  });

  it("refuses an image with more pixels than the limit", async () => {
    const testApp = await startApp();
    await mkdir(join(testApp.dataDirectory, "library/alice"), { recursive: true });
    // A flat grey PNG of 16383 x 16384, one pixel row over what is allowed; a few hundred KB.
    const huge = await sharp(Buffer.alloc(16383 * 16384), {
      raw: { width: 16383, height: 16384, channels: 1 },
      limitInputPixels: false,
    })
      .png({ compressionLevel: 9 })
      .toBuffer();
    await writeFile(join(testApp.dataDirectory, "library/alice/huge.png"), huge);
    const storage = createLocalDiskStorage(testApp.dataDirectory);
    const handlers = createMediaHandlers(storage, join(testApp.dataDirectory, "cache/.tmp"));
    await expect(runPhotoJob(handlers, "huge", "library/alice/huge.png")).rejects.toThrow(/pixel/i);
  });

  it("makes a photo thumbnail from the local path without reading the stream", async () => {
    const testApp = await startApp();
    await mkdir(join(testApp.dataDirectory, "library/alice"), { recursive: true });
    await copyFile(
      join(samples, "photo-sdr.jpg"),
      join(testApp.dataDirectory, "library/alice/p.jpg"),
    );
    const disk = createLocalDiskStorage(testApp.dataDirectory);
    const storage: Storage = {
      ...disk,
      write: (key, content) => disk.write(key, content),
      read: () => Promise.reject(new Error("read must not be used")),
      localPath: (key) => disk.localPath?.(key) ?? Promise.reject(new Error("no local path")),
    };
    const handlers = createMediaHandlers(storage, join(testApp.dataDirectory, "cache/.tmp"));
    await expect(runPhotoJob(handlers, "p1", "library/alice/p.jpg")).resolves.toBeUndefined();
    expect(await disk.stat("cache/p1/thumb.webp")).toBeDefined();
  });

  it("copies a photo below cache/.tmp when the storage has no local path, and cleans up", async () => {
    const testApp = await startApp();
    await mkdir(join(testApp.dataDirectory, "library/alice"), { recursive: true });
    await copyFile(
      join(samples, "photo-sdr.jpg"),
      join(testApp.dataDirectory, "library/alice/p.jpg"),
    );
    const disk = createLocalDiskStorage(testApp.dataDirectory);
    const storage: Storage = {
      write: (key, content) => disk.write(key, content),
      read: (key, range) => disk.read(key, range),
      stat: (key) => disk.stat(key),
      delete: (key) => disk.delete(key),
    };
    const handlers = createMediaHandlers(storage, join(testApp.dataDirectory, "cache/.tmp"));
    await expect(runPhotoJob(handlers, "p2", "library/alice/p.jpg")).resolves.toBeUndefined();
    expect(await disk.stat("cache/p2/thumb.webp")).toBeDefined();
    expect(await readdir(join(testApp.dataDirectory, "cache/.tmp"))).toEqual([]);
  });

  it("copies a video below cache/.tmp when the storage has no local path", async () => {
    const testApp = await startApp();
    await mkdir(join(testApp.dataDirectory, "library/alice"), { recursive: true });
    await copyFile(
      join(samples, "video-portrait.mp4"),
      join(testApp.dataDirectory, "library/alice/clip.mp4"),
    );
    const disk = createLocalDiskStorage(testApp.dataDirectory);
    const storage: Storage = {
      write: (key, content) => disk.write(key, content),
      read: (key, range) => disk.read(key, range),
      stat: (key) => disk.stat(key),
      delete: (key) => disk.delete(key),
    };
    const queue = createJobQueue({
      database: testApp.app.database,
      handlers: createMediaHandlers(storage, join(testApp.dataDirectory, "cache/.tmp")),
      pollIntervalMs: 20,
    });
    await queue.start();
    const id = await enqueueMediaJob(queue, {
      mediaId: "c1",
      sourceKey: "library/alice/clip.mp4",
      kind: "video",
    });
    const job = await waitForJob(testApp, id);
    await queue.stop();
    expect(job.status).toBe("done");
    expect(await storage.stat("cache/c1/thumb.webp")).toBeDefined();
    expect(await readdir(join(testApp.dataDirectory, "cache/.tmp"))).toEqual([]);
  });

  it("leaves no cache files for an item that no longer exists", async () => {
    const testApp = await startApp();
    await mkdir(join(testApp.dataDirectory, "library/alice"), { recursive: true });
    await copyFile(
      join(samples, "photo-sdr.jpg"),
      join(testApp.dataDirectory, "library/alice/gone.jpg"),
    );
    const storage = createLocalDiskStorage(testApp.dataDirectory);
    const handlers = createMediaHandlers(storage, join(testApp.dataDirectory, "cache/.tmp"), () =>
      Promise.resolve(false),
    );
    await handlers["photo-derivatives"]?.(
      {
        id: "j1",
        type: "photo-derivatives",
        payload: { mediaId: "gone", sourceKey: "library/alice/gone.jpg" },
        status: "running",
        attempts: 1,
        runAfter: new Date(),
        error: null,
      },
      new AbortController().signal,
    );
    expect(await storage.stat("cache/gone/thumb.webp")).toBeUndefined();
    expect(await storage.stat("cache/gone/preview.webp")).toBeUndefined();
  });

  it("rebuilds a cache file that went missing", async () => {
    const { testApp, job } = await runSample("photo-sdr.jpg", "photo");
    expect(job.status).toBe("done");
    await rm(join(testApp.dataDirectory, "cache/m1/thumb.webp"));
    const storage = createLocalDiskStorage(testApp.dataDirectory);
    const target = {
      mediaId: "m1",
      sourceKey: "library/alice/2026/01/photo-sdr.jpg",
      kind: "photo",
    } as const;
    const id = await enqueueMissingMediaJob(testApp.app.jobQueue, storage, target);
    expect(id).toBeDefined();
    await waitForJob(testApp, id ?? "");
    expect(await storage.stat("cache/m1/thumb.webp")).toBeDefined();
    expect(await enqueueMissingMediaJob(testApp.app.jobQueue, storage, target)).toBeUndefined();
  });
});
