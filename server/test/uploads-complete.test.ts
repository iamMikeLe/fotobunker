import { createHash, randomUUID } from "node:crypto";
import { readdir, readFile, writeFile } from "node:fs/promises";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { Upload } from "@tus/utils";
import { afterEach, describe, expect, it } from "vitest";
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
});
