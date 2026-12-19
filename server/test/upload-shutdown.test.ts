import { readdir, readFile } from "node:fs/promises";
import { Readable } from "node:stream";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import BetterSqlite3 from "better-sqlite3";
import { afterEach, describe, expect, it, vi } from "vitest";
import { createTestApp, type TestApp } from "./helpers/app.js";
import { startPhotoUpload } from "./helpers/tus.js";

const sample = join(dirname(fileURLToPath(import.meta.url)), "../../samples/photo-sdr.jpg");
let testApp: TestApp | undefined;

afterEach(async () => {
  await testApp?.close();
  testApp = undefined;
});

/**
 * Makes the first `held` storage writes wait until the test releases them (by position: 0 is the
 * first write), and notes in `events` when a write has finished. Later writes, such as a
 * thumbnail's, are not held. With `hang` the held writes never end.
 */
function holdStorageWrites(app: TestApp["app"], events: string[], held = 1, hang = false) {
  let writes = 0;
  const gates: { promise: Promise<void>; open: () => void }[] = [];
  const gate = (index: number) => {
    while (gates.length <= index) {
      let open!: () => void;
      const promise = new Promise<void>((resolve) => {
        open = resolve;
      });
      gates.push({ promise, open });
    }
    return gates[index];
  };
  const write = app.storage.write.bind(app.storage);
  app.storage.write = async (key, content) => {
    const index = writes;
    writes += 1;
    if (index < held) await (hang ? new Promise<void>(() => undefined) : gate(index)?.promise);
    const result = await write(key, content);
    events.push(`write ${String(index + 1)} finished`);
    return result;
  };
  return {
    release: (index = 0) => gate(index)?.open(),
    writes: () => writes,
    hasBegun: () =>
      vi.waitFor(() => {
        expect(writes).toBeGreaterThan(0);
      }),
  };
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
    const hold = holdStorageWrites(app, []);
    const finishing = upload.finish();
    await hold.hasBegun();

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
    const events: string[] = [];
    const stopQueue = app.jobQueue.stop;
    vi.spyOn(app.jobQueue, "stop").mockImplementation(async () => {
      await stopQueue();
      events.push("queue stopped");
    });
    const hold = holdStorageWrites(app, events, 2);
    const first = upload.finish();
    await hold.hasBegun();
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
    sendRest();
    await vi.waitFor(() => {
      expect(hold.writes()).toBe(2);
    });
    // The first ends while the second is still running
    hold.release(0);
    await new Promise((resolve) => setTimeout(resolve, 300));
    hold.release(1);
    await closing;

    expect((await first).statusCode).toBe(204);
    expect((await later).statusCode).toBe(204);
    // Thumbnail writes come in between; what counts is that the second upload was filed first
    expect(events.indexOf("write 2 finished")).toBeGreaterThanOrEqual(0);
    expect(events.indexOf("write 2 finished")).toBeLessThan(events.indexOf("queue stopped"));
    const inspect = new BetterSqlite3(databasePath, { readonly: true });
    const rows = inspect.prepare<[], { n: number }>("SELECT count(*) AS n FROM media").get();
    inspect.close();
    expect(rows?.n).toBe(2);
  });

  it("does not wait for ever for a completion that hangs", async () => {
    const { app, upload } = await start();
    const hold = holdStorageWrites(app, [], 1, true);
    void upload.finish();
    await hold.hasBegun();

    const startedAt = Date.now();
    await app.close();
    expect(Date.now() - startedAt).toBeLessThan(4000);
  });
});
