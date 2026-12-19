import { createHash, randomUUID } from "node:crypto";
import { readdir, readFile, rm, writeFile } from "node:fs/promises";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { Upload } from "@tus/utils";
import { afterEach, describe, expect, it } from "vitest";
import { createLibraryStore } from "../src/media/library-store.js";
import { trashRetentionMs } from "../src/media/trash.js";
import { createMediaStore } from "../src/media/store.js";
import { completeUpload } from "../src/uploads/complete.js";
import { createUserStore } from "../src/users/store.js";
import { createTestApp, type TestApp } from "./helpers/app.js";

const sample = join(dirname(fileURLToPath(import.meta.url)), "../../samples/photo-sdr.jpg");
let testApp: TestApp | undefined;

afterEach(async () => {
  await testApp?.close();
  testApp = undefined;
});

async function filesIn(directory: string): Promise<string[]> {
  const entries = await readdir(directory, { recursive: true, withFileTypes: true });
  return entries.filter((entry) => entry.isFile()).map((entry) => entry.name);
}

describe("completing an upload", { timeout: 30_000 }, () => {
  it("removes the file and the row when the thumbnail job cannot be queued", async () => {
    testApp = await createTestApp();
    const { app, dataDirectory } = testApp;
    await app.ready();
    const userStore = createUserStore(app.database);
    const [admin] = await userStore.listUsers();
    const bytes = await readFile(sample);
    const id = randomUUID().replaceAll("-", "");
    await writeFile(join(dataDirectory, "uploads", id), bytes);
    const upload = new Upload({
      id,
      size: bytes.length,
      offset: bytes.length,
      metadata: {
        user_id: admin?.id ?? "",
        sha256: createHash("sha256").update(bytes).digest("hex"),
        taken_at: "2024-06-15T08:30:00Z",
        kind: "photo",
        mime: "image/jpeg",
        width: "4080",
        height: "3060",
        original_bytes: String(bytes.length),
      },
    });

    await expect(
      completeUpload(
        {
          userStore,
          mediaStore: createMediaStore(app.database),
          library: createLibraryStore(app.database),
          storage: app.storage,
          queueDerivatives: () => Promise.reject(new Error("queue is down")),
          uploadPath: (uploadId) => join(dataDirectory, "uploads", uploadId),
          discard: () => Promise.resolve(),
        },
        upload,
      ),
    ).rejects.toThrow("queue is down");

    expect(await filesIn(join(dataDirectory, "library"))).toEqual([]);
    expect(await createMediaStore(app.database).usedBytes(admin?.id ?? "")).toBe(0);
  });

  describe("the photo size limit", () => {
    async function completeWithLimit(limit: number) {
      testApp = await createTestApp();
      const { app, dataDirectory } = testApp;
      await app.ready();
      const userStore = createUserStore(app.database);
      const mediaStore = createMediaStore(app.database);
      const [admin] = await userStore.listUsers();
      const bytes = await readFile(sample);
      const id = randomUUID().replaceAll("-", "");
      await writeFile(join(dataDirectory, "uploads", id), bytes);
      const upload = new Upload({
        id,
        size: bytes.length,
        offset: bytes.length,
        metadata: {
          user_id: admin?.id ?? "",
          sha256: createHash("sha256").update(bytes).digest("hex"),
          taken_at: "2024-06-15T08:30:00Z",
          // Declared as a video: the limit holds on the detected type, which is a photo.
          kind: "photo",
          mime: "image/jpeg",
          width: "4080",
          height: "3060",
          original_bytes: String(bytes.length),
        },
      });
      let discarded = false;
      const attempt = completeUpload(
        {
          userStore,
          mediaStore,
          library: createLibraryStore(app.database),
          storage: app.storage,
          queueDerivatives: () => Promise.resolve(),
          uploadPath: (uploadId) => join(dataDirectory, "uploads", uploadId),
          discard: () => {
            discarded = true;
            return Promise.resolve();
          },
          photoLimitBytes: limit,
        },
        upload,
      );
      return {
        attempt,
        size: bytes.length,
        wasDiscarded: () => discarded,
        library: () => filesIn(join(dataDirectory, "library")),
        usedBytes: () => mediaStore.usedBytes(admin?.id ?? ""),
      };
    }

    it("refuses a photo over the limit with 413 and leaves no file or row", async () => {
      const run = await completeWithLimit(1000);
      await expect(run.attempt).rejects.toMatchObject({ status_code: 413 });
      await expect(run.attempt).rejects.toThrow("larger");
      expect(run.wasDiscarded()).toBe(true);
      expect(await run.library()).toEqual([]);
      expect(await run.usedBytes()).toBe(0);
    });

    it("accepts a photo exactly at the limit", async () => {
      const bytes = await readFile(sample);
      const run = await completeWithLimit(bytes.length);
      await expect(run.attempt).resolves.toBeTypeOf("string");
      expect(await run.library()).toHaveLength(1);
    });
  });

  it("refuses a second completion of an upload that is being completed", async () => {
    testApp = await createTestApp();
    const { app, dataDirectory } = testApp;
    await app.ready();
    const userStore = createUserStore(app.database);
    const [admin] = await userStore.listUsers();
    const bytes = await readFile(sample);
    const id = randomUUID().replaceAll("-", "");
    await writeFile(join(dataDirectory, "uploads", id), bytes);
    const upload = new Upload({
      id,
      size: bytes.length,
      offset: bytes.length,
      metadata: {
        user_id: admin?.id ?? "",
        sha256: createHash("sha256").update(bytes).digest("hex"),
        taken_at: "2024-06-15T08:30:00Z",
        kind: "photo",
        mime: "image/jpeg",
        width: "4080",
        height: "3060",
        original_bytes: String(bytes.length),
      },
    });
    const dependencies = {
      userStore,
      mediaStore: createMediaStore(app.database),
      library: createLibraryStore(app.database),
      storage: app.storage,
      queueDerivatives: () => new Promise((resolve) => setTimeout(resolve, 200)),
      uploadPath: (uploadId: string) => join(dataDirectory, "uploads", uploadId),
      discard: () => Promise.resolve(),
    };
    const results = await Promise.allSettled([
      completeUpload(dependencies, upload),
      completeUpload(dependencies, upload),
    ]);
    expect(results.map((result) => result.status).sort()).toEqual(["fulfilled", "rejected"]);
    expect(results.find((result) => result.status === "rejected")).toMatchObject({
      reason: { status_code: 409 },
    });
  });

  it("returns the existing item when the original was uploaded before, and stores nothing new", async () => {
    testApp = await createTestApp();
    const { app, dataDirectory } = testApp;
    await app.ready();
    const userStore = createUserStore(app.database);
    const mediaStore = createMediaStore(app.database);
    const [admin] = await userStore.listUsers();
    const original = await readFile(sample);
    const originalSha256 = createHash("sha256").update(original).digest("hex");
    const dependencies = {
      userStore,
      mediaStore,
      library: createLibraryStore(app.database),
      storage: app.storage,
      queueDerivatives: () => Promise.resolve(),
      uploadPath: (uploadId: string) => join(dataDirectory, "uploads", uploadId),
      discard: (uploadId: string) => rm(join(dataDirectory, "uploads", uploadId), { force: true }),
    };
    async function complete(bytes: Buffer, originalHash: string | undefined) {
      const id = randomUUID().replaceAll("-", "");
      await writeFile(join(dataDirectory, "uploads", id), bytes);
      const upload = new Upload({
        id,
        size: bytes.length,
        offset: bytes.length,
        metadata: {
          user_id: admin?.id ?? "",
          sha256: createHash("sha256").update(bytes).digest("hex"),
          ...(originalHash === undefined ? {} : { original_sha256: originalHash }),
          taken_at: "2024-06-15T08:30:00Z",
          kind: "photo",
          mime: "image/jpeg",
          width: "4080",
          height: "3060",
          original_bytes: String(original.length),
        },
      });
      return { id, mediaId: await completeUpload(dependencies, upload) };
    }

    const first = await complete(original, undefined);
    // A different file (one more trailing byte; still a JPEG) standing for the same original.
    const reencoded = await complete(Buffer.concat([original, Buffer.from([0])]), originalSha256);

    expect(reencoded.mediaId).toBe(first.mediaId);
    // Trashed in the meantime: the same original brings it back.
    const library = createLibraryStore(app.database);
    await library.moveToTrash(admin?.id ?? "", first.mediaId, new Date());
    const restored = await complete(Buffer.concat([original, Buffer.from([1])]), originalSha256);
    expect(restored.mediaId).toBe(first.mediaId);
    expect(
      (await library.listTimeline(admin?.id ?? "", { limit: 10 })).map((item) => item.id),
    ).toEqual([first.mediaId]);
    expect(await filesIn(join(dataDirectory, "library"))).toHaveLength(1);
    expect(await filesIn(join(dataDirectory, "uploads"))).toEqual([]);
  });

  it("replaces a trashed copy that is past the retention time instead of waiting for the sweep", async () => {
    testApp = await createTestApp();
    const { app, dataDirectory } = testApp;
    await app.ready();
    const userStore = createUserStore(app.database);
    const [admin] = await userStore.listUsers();
    const userId = admin?.id ?? "";
    const library = createLibraryStore(app.database);
    const original = await readFile(sample);
    const dependencies = {
      userStore,
      mediaStore: createMediaStore(app.database),
      library,
      storage: app.storage,
      queueDerivatives: () => Promise.resolve(),
      uploadPath: (uploadId: string) => join(dataDirectory, "uploads", uploadId),
      discard: (uploadId: string) => rm(join(dataDirectory, "uploads", uploadId), { force: true }),
    };
    async function complete(bytes: Buffer, originalHash: string) {
      const id = randomUUID().replaceAll("-", "");
      await writeFile(join(dataDirectory, "uploads", id), bytes);
      return completeUpload(
        dependencies,
        new Upload({
          id,
          size: bytes.length,
          offset: bytes.length,
          metadata: {
            user_id: userId,
            sha256: createHash("sha256").update(bytes).digest("hex"),
            original_sha256: originalHash,
            taken_at: "2024-06-15T08:30:00Z",
            kind: "photo",
            mime: "image/jpeg",
            width: "4080",
            height: "3060",
            original_bytes: String(original.length),
          },
        }),
      );
    }
    const originalHash = createHash("sha256").update(original).digest("hex");
    const first = await complete(original, originalHash);
    await library.moveToTrash(userId, first, new Date(Date.now() - trashRetentionMs - 60_000));

    const second = await complete(Buffer.concat([original, Buffer.from([2])]), originalHash);

    expect(second).not.toBe(first);
    expect(await library.find(userId, first)).toBeUndefined();
    expect((await library.listTimeline(userId, { limit: 10 })).map((item) => item.id)).toEqual([
      second,
    ]);
    expect(await filesIn(join(dataDirectory, "library"))).toHaveLength(1);
  });
});
