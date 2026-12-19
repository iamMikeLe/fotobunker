import { readdir, readFile } from "node:fs/promises";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import BetterSqlite3 from "better-sqlite3";
import { afterEach, describe, expect, it } from "vitest";
import { createTestApp, type TestApp } from "./helpers/app.js";
import { startPhotoUpload } from "./helpers/tus.js";

const sample = join(dirname(fileURLToPath(import.meta.url)), "../../samples/photo-sdr.jpg");
let testApp: TestApp | undefined;

afterEach(async () => {
  await testApp?.close();
  testApp = undefined;
});

/** Makes the storage wait for `release` before it writes, and tells when a write has begun. */
function holdStorageWrites(app: TestApp["app"], hang = false) {
  let begun!: () => void;
  const hasBegun = new Promise<void>((resolve) => {
    begun = resolve;
  });
  let release!: () => void;
  const released = new Promise<void>((resolve) => {
    release = resolve;
  });
  const write = app.storage.write.bind(app.storage);
  app.storage.write = async (key, content) => {
    begun();
    await (hang ? new Promise<void>(() => undefined) : released);
    return write(key, content);
  };
  return { hasBegun, release };
}

async function start() {
  testApp = await createTestApp();
  await testApp.app.ready();
  const authorization = await testApp.adminAuthorization();
  const upload = await startPhotoUpload(testApp.app, authorization, await readFile(sample));
  return { ...testApp, upload };
}

describe("closing while an upload is being completed", { timeout: 30_000 }, () => {
  it("waits for it, so the file and its row both exist", async () => {
    const { app, dataDirectory, databasePath, upload } = await start();
    const hold = holdStorageWrites(app);
    const finishing = upload.finish();
    await hold.hasBegun;

    const closing = app.close();
    setTimeout(hold.release, 100);
    await closing;

    expect((await finishing).statusCode).toBe(204);
    const files = await readdir(join(dataDirectory, "library"), { recursive: true });
    expect(files.filter((name) => name.endsWith(".jpg"))).toHaveLength(1);
    const inspect = new BetterSqlite3(databasePath, { readonly: true });
    const rows = inspect.prepare<[], { n: number }>("SELECT count(*) AS n FROM media").get();
    inspect.close();
    expect(rows?.n).toBe(1);
  });

  it("does not wait for ever for a completion that hangs", async () => {
    const { app, upload } = await start();
    const hold = holdStorageWrites(app, true);
    void upload.finish();
    await hold.hasBegun;

    const startedAt = Date.now();
    await app.close();
    expect(Date.now() - startedAt).toBeLessThan(4000);
  });
});
