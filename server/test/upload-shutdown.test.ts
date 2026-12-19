import { readdir, readFile } from "node:fs/promises";
import { Readable } from "node:stream";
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
  let writes = 0;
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
    writes += 1;
    begun();
    await (hang ? new Promise<void>(() => undefined) : released);
    // A later write ends well after the first one, and after the rest of closing would have finished
    if (writes > 1) await new Promise((resolve) => setTimeout(resolve, 1500));
    return write(key, content);
  };
  return { hasBegun, release, writes: () => writes };
}

async function start() {
  testApp = await createTestApp();
  await testApp.app.ready();
  const authorization = await testApp.adminAuthorization();
  const bytes = await readFile(sample);
  const upload = await startPhotoUpload(testApp.app, authorization, bytes);
  // Different bytes, so the second upload is a new item and not a duplicate of the first
  const second = await startPhotoUpload(
    testApp.app,
    authorization,
    Buffer.concat([bytes, Buffer.from([0])]),
  );
  return { ...testApp, upload, second };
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

  it("also waits for a completion that starts while it waits", async () => {
    const { app, databasePath, upload, second } = await start();
    const hold = holdStorageWrites(app);
    const first = upload.finish();
    await hold.hasBegun;

    // The second request is under way, but its last bytes arrive only after closing has begun
    let sendRest!: () => void;
    const restSent = new Promise<void>((resolve) => {
      sendRest = resolve;
    });
    const later = second.finish(
      Readable.from(
        (async function* () {
          await restSent;
          yield second.bytes;
        })(),
      ),
    );
    const closing = app.close();
    // The first completion ends at once; the second one's bytes arrive after that
    hold.release();
    await new Promise((resolve) => setTimeout(resolve, 100));
    sendRest();
    await closing;

    expect((await first).statusCode).toBe(204);
    expect((await later).statusCode).toBe(204);
    const inspect = new BetterSqlite3(databasePath, { readonly: true });
    const rows = inspect.prepare<[], { n: number }>("SELECT count(*) AS n FROM media").get();
    inspect.close();
    expect(rows?.n).toBe(2);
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
