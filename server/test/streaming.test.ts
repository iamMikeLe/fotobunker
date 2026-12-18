import { readFile } from "node:fs/promises";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { afterEach, describe, expect, it } from "vitest";
import { jobs } from "../src/database/schema.sqlite.js";
import { createLibraryStore } from "../src/media/library-store.js";
import { createJobStore } from "../src/processing/store.js";
import { createTestApp, type TestApp } from "./helpers/app.js";
import { addUser, seedMedia } from "./helpers/library.js";

const sample = join(dirname(fileURLToPath(import.meta.url)), "../../samples/photo-sdr.jpg");
let testApp: TestApp | undefined;

afterEach(async () => {
  await testApp?.close();
  testApp = undefined;
});

async function start() {
  testApp = await createTestApp();
  await testApp.app.ready();
  const { app } = testApp;
  const alice = await addUser(app, "alice");
  const bob = await addUser(app, "bob");
  const get = (
    user: { authorization: string },
    url: string,
    headers: Record<string, string> = {},
    method: "GET" | "HEAD" = "GET",
  ) =>
    app.inject({
      method,
      url: `/api/v1${url}`,
      headers: { authorization: user.authorization, ...headers },
    });
  return { app, alice, bob, get };
}

function jobCount(app: TestApp["app"], mediaId: string): number {
  if (app.database.dialect !== "sqlite") throw new Error("tests use SQLite");
  return app.database.db
    .select()
    .from(jobs)
    .all()
    .filter((job) => job.payload["mediaId"] === mediaId).length;
}

describe("owner check", () => {
  it("answers 404 on every file route for another user's media, and for an unknown id", async () => {
    const { app, alice, bob, get } = await start();
    const { id } = await seedMedia(app, alice, { withCache: true });
    for (const route of ["thumb", "preview", "file"]) {
      expect((await get(alice, `/media/${id}/${route}`)).statusCode).toBe(200);
      const other = await get(bob, `/media/${id}/${route}`);
      expect(other.statusCode).toBe(404);
      expect((await get(bob, `/media/${id}/${route}`, {}, "HEAD")).statusCode).toBe(404);
      expect(other.json<{ code: string }>().code).toBe("not_found");
      const unknown = await get(bob, `/media/0b7a2c1e-6d52-4b57-9a77-0f3f5b1c9d10/${route}`);
      expect(unknown.statusCode).toBe(404);
    }
  });

  it("needs the bearer token, and a token in the query does not count", async () => {
    const { app, alice } = await start();
    const { id } = await seedMedia(app, alice);
    const token = alice.authorization.replace("Bearer ", "");
    const bare = await app.inject({ method: "GET", url: `/api/v1/media/${id}/file` });
    expect(bare.statusCode).toBe(401);
    const query = await app.inject({
      method: "GET",
      url: `/api/v1/media/${id}/file?token=${token}&access_token=${token}`,
    });
    expect(query.statusCode).toBe(401);
  });

  it("still serves an item in the trash to its owner", async () => {
    const { app, alice, get } = await start();
    const { id } = await seedMedia(app, alice);
    await createLibraryStore(app.database).moveToTrash(alice.id, id, new Date());
    expect((await get(alice, `/media/${id}/file`)).statusCode).toBe(200);
  });
});

describe("the whole file", () => {
  it("sends the stored type, private cache headers, an ETag and a safe disposition", async () => {
    const { app, alice, get } = await start();
    const { id } = await seedMedia(app, alice, { mime: "video/mp4" });
    const response = await get(alice, `/media/${id}/file`);
    expect(response.statusCode).toBe(200);
    expect(response.body).toBe("abcdefghij");
    expect(response.headers["content-type"]).toBe("video/mp4");
    expect(response.headers["content-length"]).toBe("10");
    expect(response.headers["accept-ranges"]).toBe("bytes");
    expect(response.headers["cache-control"]).toContain("private");
    expect(response.headers["etag"]).toMatch(/^"[^"]+"$/);
    expect(response.headers["x-content-type-options"]).toBe("nosniff");
    expect(response.headers["content-security-policy"]).toBe("sandbox; default-src 'none'");
    expect(response.headers["content-disposition"]).toBe(`inline; filename="${id}.bin"`);
    expect((await get(alice, `/media/${id}/file`)).headers["etag"]).toBe(response.headers["etag"]);
  });

  it("sends only the headers for HEAD", async () => {
    const { app, alice, get } = await start();
    const { id } = await seedMedia(app, alice);
    const response = await get(alice, `/media/${id}/file`, {}, "HEAD");
    expect(response.statusCode).toBe(200);
    expect(response.body).toBe("");
    expect(response.headers["content-length"]).toBe("10");
  });

  it("answers 304 without a body when If-None-Match has the tag, and 200 for another tag", async () => {
    const { app, alice, get } = await start();
    const { id } = await seedMedia(app, alice);
    const etag = String((await get(alice, `/media/${id}/file`)).headers["etag"]);
    const same = await get(alice, `/media/${id}/file`, { "if-none-match": etag });
    expect(same.statusCode).toBe(304);
    expect(same.body).toBe("");
    expect(same.headers["etag"]).toBe(etag);
    expect(same.headers["cache-control"]).toContain("private");
    expect((await get(alice, `/media/${id}/file`, { "if-none-match": '"other"' })).statusCode).toBe(
      200,
    );
  });

  it("does not answer 304 to somebody else's tag request", async () => {
    const { app, alice, bob, get } = await start();
    const { id } = await seedMedia(app, alice);
    const etag = String((await get(alice, `/media/${id}/file`)).headers["etag"]);
    expect((await get(bob, `/media/${id}/file`, { "if-none-match": etag })).statusCode).toBe(404);
  });
});

describe("range requests", () => {
  it("returns exactly the last byte with 206 when the range covers it", async () => {
    const { app, alice, get } = await start();
    const { id } = await seedMedia(app, alice);
    for (const range of ["bytes=9-9", "bytes=-1", "bytes=9-", "bytes=9-500"]) {
      const response = await get(alice, `/media/${id}/file`, { range });
      expect(response.statusCode, range).toBe(206);
      expect(response.body, range).toBe("j");
      expect(response.headers["content-range"], range).toBe("bytes 9-9/10");
      expect(response.headers["content-length"], range).toBe("1");
      expect(response.headers["accept-ranges"]).toBe("bytes");
    }
  });

  it("serves a middle range, an open-ended range and a suffix range", async () => {
    const { app, alice, get } = await start();
    const { id } = await seedMedia(app, alice);
    const middle = await get(alice, `/media/${id}/file`, { range: "bytes=2-4" });
    expect([middle.statusCode, middle.body, middle.headers["content-range"]]).toEqual([
      206,
      "cde",
      "bytes 2-4/10",
    ]);
    const open = await get(alice, `/media/${id}/file`, { range: "bytes=7-" });
    expect([open.body, open.headers["content-range"]]).toEqual(["hij", "bytes 7-9/10"]);
    const suffix = await get(alice, `/media/${id}/file`, { range: "bytes=-4" });
    expect([suffix.body, suffix.headers["content-range"]]).toEqual(["ghij", "bytes 6-9/10"]);
  });

  it("answers 416 with the size when the range starts past the end", async () => {
    const { app, alice, get } = await start();
    const { id } = await seedMedia(app, alice);
    const response = await get(alice, `/media/${id}/file`, { range: "bytes=10-" });
    expect(response.statusCode).toBe(416);
    expect(response.headers["content-range"]).toBe("bytes */10");
    expect(response.json<{ code: string }>().code).toBe("range_not_satisfiable");
  });

  it("ignores a range it cannot read and sends the whole file, also for several ranges", async () => {
    const { app, alice, get } = await start();
    const { id } = await seedMedia(app, alice);
    for (const range of ["bytes=0-1,4-5", "bytes=5-2", "lines=1-2", "bytes=x-y"]) {
      const response = await get(alice, `/media/${id}/file`, { range });
      expect(response.statusCode, range).toBe(200);
      expect(response.body, range).toBe("abcdefghij");
    }
  });

  it("honours If-Range only while the tag matches", async () => {
    const { app, alice, get } = await start();
    const { id } = await seedMedia(app, alice);
    const etag = String((await get(alice, `/media/${id}/file`)).headers["etag"]);
    const match = await get(alice, `/media/${id}/file`, { range: "bytes=0-1", "if-range": etag });
    expect([match.statusCode, match.body]).toEqual([206, "ab"]);
    const stale = await get(alice, `/media/${id}/file`, {
      range: "bytes=0-1",
      "if-range": '"old"',
    });
    expect([stale.statusCode, stale.body]).toEqual([200, "abcdefghij"]);
  });

  it("answers a HEAD range request with the headers of the part", async () => {
    const { app, alice, get } = await start();
    const { id } = await seedMedia(app, alice);
    const response = await get(alice, `/media/${id}/file`, { range: "bytes=2-4" }, "HEAD");
    expect([response.statusCode, response.body, response.headers["content-length"]]).toEqual([
      206,
      "",
      "3",
    ]);
  });
});

describe("thumbnails and previews", () => {
  it("serves the cached thumbnail and preview as WebP", async () => {
    const { app, alice, get } = await start();
    const { id } = await seedMedia(app, alice, { withCache: true });
    const thumb = await get(alice, `/media/${id}/thumb`);
    expect([thumb.statusCode, thumb.body, thumb.headers["content-type"]]).toEqual([
      200,
      "thumb",
      "image/webp",
    ]);
    const preview = await get(alice, `/media/${id}/preview`, { range: "bytes=0-2" });
    expect([preview.statusCode, preview.body]).toEqual([206, "pre"]);
    expect(thumb.headers["etag"]).not.toBe(
      (await get(alice, `/media/${id}/preview`)).headers["etag"],
    );
  });

  it("queues a missing thumbnail, answers a retryable 404, and serves it once it exists", async () => {
    const { app, alice, get } = await start();
    const content = await readFile(sample);
    const { id } = await seedMedia(app, alice, { kind: "photo", mime: "image/jpeg", content });

    const first = await get(alice, `/media/${id}/thumb`);
    expect(first.statusCode).toBe(404);
    expect(first.json<{ code: string }>().code).toBe("derivative_not_ready");
    expect(first.headers["retry-after"]).toBeDefined();

    const deadline = Date.now() + 60_000;
    let response = await get(alice, `/media/${id}/thumb`);
    while (response.statusCode === 404 && Date.now() < deadline) {
      await new Promise((resolve) => setTimeout(resolve, 200));
      response = await get(alice, `/media/${id}/thumb`);
    }
    expect(response.statusCode).toBe(200);
    expect(response.headers["content-type"]).toBe("image/webp");
    expect((await get(alice, `/media/${id}/preview`)).statusCode).toBe(200);
  }, 90_000);

  it("adds no job while one for the item is pending, and keeps answering retryable", async () => {
    const { app, alice, get } = await start();
    const { id, path } = await seedMedia(app, alice, { kind: "photo" });
    await app.jobQueue.enqueue(
      "photo-derivatives",
      { mediaId: id, sourceKey: path },
      new Date(Date.now() + 3_600_000),
    );
    for (let poll = 0; poll < 3; poll += 1) {
      const response = await get(alice, `/media/${id}/thumb`);
      expect(response.statusCode).toBe(404);
      expect(response.json<{ code: string }>().code).toBe("derivative_not_ready");
      expect(response.headers["retry-after"]).toBeDefined();
    }
    expect(jobCount(app, id)).toBe(1);
  });

  it("does not queue again after a failed job, and says asking again will not help", async () => {
    const { app, alice, get } = await start();
    const { id, path } = await seedMedia(app, alice, { kind: "photo" });
    const jobId = await app.jobQueue.enqueue(
      "photo-derivatives",
      { mediaId: id, sourceKey: path },
      new Date(Date.now() + 3_600_000),
    );
    await createJobStore(app.database).fail(jobId, "cannot decode");
    for (const route of ["thumb", "preview"]) {
      const response = await get(alice, `/media/${id}/${route}`);
      expect(response.statusCode).toBe(404);
      expect(response.json<{ code: string }>().code).toBe("derivative_failed");
      expect(response.headers["retry-after"]).toBeUndefined();
    }
    expect(jobCount(app, id)).toBe(1);
  });

  it("does not rebuild for an item in the trash", async () => {
    const { app, alice, get } = await start();
    const { id } = await seedMedia(app, alice, { kind: "photo" });
    await createLibraryStore(app.database).moveToTrash(alice.id, id, new Date());
    const response = await get(alice, `/media/${id}/thumb`);
    expect(response.statusCode).toBe(404);
    expect(response.json<{ code: string }>().code).toBe("not_found");
    expect(jobCount(app, id)).toBe(0);
  });

  it("answers 404 not_found when the original is gone from storage", async () => {
    const { app, alice, get } = await start();
    const { id, path } = await seedMedia(app, alice);
    await app.storage.delete(path);
    const response = await get(alice, `/media/${id}/file`);
    expect(response.statusCode).toBe(404);
    expect(response.json<{ code: string }>().code).toBe("not_found");
  });
});
