import { createHash } from "node:crypto";
import { mkdir, readdir, readFile, stat, writeFile } from "node:fs/promises";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { afterEach, describe, expect, it, vi } from "vitest";
import { media } from "../src/database/schema.sqlite.js";
import { photoLimitBytes } from "../src/uploads/limits.js";
import { createTestApp, type TestApp } from "./helpers/app.js";

const sample = join(dirname(fileURLToPath(import.meta.url)), "../../samples/photo-sdr.jpg");
let testApp: TestApp | undefined;

afterEach(async () => {
  await testApp?.close();
  testApp = undefined;
});

function sha256(bytes: Buffer): string {
  return createHash("sha256").update(bytes).digest("hex");
}

function encodeMetadata(fields: Record<string, string>): string {
  return Object.entries(fields)
    .map(([key, value]) => `${key} ${Buffer.from(value).toString("base64")}`)
    .join(",");
}

async function start(environment: Record<string, string> = {}) {
  testApp = await createTestApp({ environment });
  const { app } = testApp;
  await app.ready();
  const admin = await testApp.adminAuthorization();
  const createUser = async (username: string, quotaBytes: number | null = null) => {
    await app.inject({
      method: "POST",
      url: "/api/v1/admin/users",
      headers: { authorization: admin },
      payload: { username, password: "a-long-password", quotaBytes },
    });
    const login = await app.inject({
      method: "POST",
      url: "/api/v1/auth/login",
      payload: { username, password: "a-long-password" },
    });
    return `Bearer ${login.json<{ accessToken: string }>().accessToken}`;
  };

  function metadataFor(bytes: Buffer, change: Record<string, string> = {}) {
    return {
      sha256: sha256(bytes),
      taken_at: "2024-06-15T10:30:00+02:00",
      timezone: "Europe/Paris",
      kind: "photo",
      mime: "image/jpeg",
      width: "4080",
      height: "3060",
      original_bytes: String(bytes.length + 1000),
      preset: "balanced",
      ...change,
    };
  }

  const create = (authorization: string, length: number, fields: Record<string, string>) =>
    app.inject({
      method: "POST",
      url: "/api/v1/uploads",
      headers: {
        authorization,
        "tus-resumable": "1.0.0",
        "upload-length": String(length),
        "upload-metadata": encodeMetadata(fields),
      },
    });

  const patch = (authorization: string, location: string, offset: number, chunk: Buffer) =>
    app.inject({
      method: "PATCH",
      url: location,
      headers: {
        authorization,
        "tus-resumable": "1.0.0",
        "upload-offset": String(offset),
        "content-type": "application/offset+octet-stream",
      },
      payload: chunk,
    });

  /** Creates the upload and sends the bytes in chunks; resolves to the last response. */
  async function upload(
    authorization: string,
    bytes: Buffer,
    fields: Record<string, string> = metadataFor(bytes),
    chunkSize = 2 * 1024 * 1024,
  ) {
    const created = await create(authorization, bytes.length, fields);
    expect(created.statusCode).toBe(201);
    const location = String(created.headers["location"]);
    let last = created;
    for (let offset = 0; offset < bytes.length; offset += chunkSize) {
      last = await patch(
        authorization,
        new URL(location).pathname,
        offset,
        bytes.subarray(offset, offset + chunkSize),
      );
    }
    return { created, location: new URL(location).pathname, last };
  }

  const check = (authorization: string, hash: string) =>
    app.inject({
      method: "GET",
      url: `/api/v1/media/check?sha256=${hash}`,
      headers: { authorization },
    });

  const rows = () =>
    testApp?.app.database.dialect === "sqlite"
      ? testApp.app.database.db.select().from(media).all()
      : [];

  async function files(folder: string): Promise<string[]> {
    const entries = await readdir(join(testApp?.dataDirectory ?? "", folder), {
      recursive: true,
      withFileTypes: true,
    }).catch(() => []);
    return entries
      .filter((entry) => entry.isFile())
      .map((entry) => join(entry.parentPath, entry.name));
  }

  return { app, admin, createUser, metadataFor, create, patch, upload, check, rows, files };
}

describe("tus uploads", { timeout: 60_000 }, () => {
  it("files an uploaded photo in its dated folder, saves the row and makes the thumbnail", async () => {
    const { createUser, upload, rows, check, files } = await start();
    const bytes = await readFile(sample);
    const ana = await createUser("ana");

    const { last } = await upload(ana, bytes);
    expect(last.statusCode).toBe(204);

    const [row] = rows();
    expect(rows()).toHaveLength(1);
    expect(row).toMatchObject({
      kind: "photo",
      mime: "image/jpeg",
      sha256: sha256(bytes),
      bytes: bytes.length,
      originalBytes: bytes.length + 1000,
      width: 4080,
      height: 3060,
      timezone: "Europe/Paris",
      preset: "balanced",
    });
    expect(row?.takenAt.toISOString()).toBe("2024-06-15T08:30:00.000Z");
    expect(row?.path).toBe(`library/ana/2024/06/20240615_103000_${row?.id ?? ""}.jpg`);
    expect(last.headers["media-id"]).toBe(row?.id);
    const stored = await stat(join(testApp?.dataDirectory ?? "", row?.path ?? ""));
    expect(stored.size).toBe(bytes.length);
    expect(await files("uploads")).toEqual([]);

    expect((await check(ana, sha256(bytes))).json()).toEqual({ mediaId: row?.id });
    const deadline = Date.now() + 30_000;
    const hasThumbnail = async () =>
      (await files("cache")).some((file) => file.endsWith("/thumb.webp"));
    while (!(await hasThumbnail()) && Date.now() < deadline) {
      await new Promise((resolve) => setTimeout(resolve, 100));
    }
    expect(await files("cache")).toEqual(
      expect.arrayContaining([expect.stringContaining(`${row?.id ?? ""}/thumb.webp`)]),
    );
  });

  it("resumes: HEAD tells the offset after a first chunk", async () => {
    const { app, createUser, create, patch, metadataFor } = await start();
    const bytes = await readFile(sample);
    const ana = await createUser("ana");
    const created = await create(ana, bytes.length, metadataFor(bytes));
    const location = new URL(String(created.headers["location"])).pathname;
    await patch(ana, location, 0, bytes.subarray(0, 1000));
    const head = await app.inject({
      method: "HEAD",
      url: location,
      headers: { authorization: ana, "tus-resumable": "1.0.0" },
    });
    expect(head.headers["upload-offset"]).toBe("1000");
    expect(head.headers["upload-length"]).toBe(String(bytes.length));
  });

  it("refuses a checksum mismatch and leaves no file or row", async () => {
    const { createUser, upload, metadataFor, rows, files } = await start();
    const bytes = await readFile(sample);
    const ana = await createUser("ana");
    const { last } = await upload(ana, bytes, {
      ...metadataFor(bytes),
      sha256: "0".repeat(64),
    });
    expect(last.statusCode).toBe(422);
    expect(rows()).toHaveLength(0);
    expect(await files("library")).toEqual([]);
    expect(await files("uploads")).toEqual([]);
  });

  it("refuses a file whose bytes are not a photo or a video with 415", async () => {
    const { createUser, upload, rows, files } = await start();
    const bytes = Buffer.from("#!/bin/sh\necho not an image\n".repeat(20));
    const ana = await createUser("ana");
    const { last } = await upload(ana, bytes);
    expect(last.statusCode).toBe(415);
    expect(rows()).toHaveLength(0);
    expect(await files("library")).toEqual([]);
    expect(await files("uploads")).toEqual([]);
  });

  it("refuses JPEG bytes declared as a video with 415 and keeps nothing", async () => {
    const { createUser, upload, metadataFor, rows, files } = await start();
    const bytes = await readFile(sample);
    const ana = await createUser("ana");
    const { last } = await upload(ana, bytes, metadataFor(bytes, { kind: "video" }));
    expect(last.statusCode).toBe(415);
    expect(rows()).toHaveLength(0);
    expect(await files("library")).toEqual([]);
    expect(await files("uploads")).toEqual([]);
  });

  it("refuses a declared size over the quota before taking data, and allows exactly the quota", async () => {
    const { createUser, create, metadataFor, upload, rows } = await start();
    const bytes = await readFile(sample);
    const tight = await createUser("tight", bytes.length - 1);
    const refused = await create(tight, bytes.length, metadataFor(bytes));
    expect(refused.statusCode).toBe(413);
    expect(refused.json()).toMatchObject({ code: "payload_too_large" });

    const exact = await createUser("exact", bytes.length);
    expect((await upload(exact, bytes)).last.statusCode).toBe(204);
    expect(rows()).toHaveLength(1);
  });

  it("refuses a declared size over the upload limit with 413", async () => {
    const { createUser, create, metadataFor } = await start({ UPLOAD_LIMIT_BYTES: "1000" });
    const ana = await createUser("ana");
    const bytes = Buffer.alloc(1001, 1);
    expect((await create(ana, bytes.length, metadataFor(bytes))).statusCode).toBe(413);
  });

  it("refuses a declared photo over the photo size limit before taking data", async () => {
    const { createUser, create, metadataFor, rows } = await start();
    const ana = await createUser("ana");
    const bytes = Buffer.from("not important");
    const over = await create(ana, photoLimitBytes + 1, metadataFor(bytes));
    expect(over.statusCode).toBe(413);
    expect(over.json()).toMatchObject({ code: "payload_too_large" });
    expect(rows()).toHaveLength(0);

    const exact = await create(ana, photoLimitBytes, metadataFor(bytes));
    expect(exact.statusCode).toBe(201);
    // The photo limit does not apply to a video.
    const video = await create(ana, photoLimitBytes + 1, metadataFor(bytes, { kind: "video" }));
    expect(video.statusCode).toBe(201);
  });

  it("answers a duplicate upload with the existing media and keeps one row and one file", async () => {
    const { createUser, upload, rows, files } = await start();
    const bytes = await readFile(sample);
    const ana = await createUser("ana");
    const first = await upload(ana, bytes);
    const second = await upload(ana, bytes);
    expect(second.last.statusCode).toBe(204);
    expect(second.last.headers["media-id"]).toBe(first.last.headers["media-id"]);
    expect(rows()).toHaveLength(1);
    expect(await files("library")).toHaveLength(1);
    expect(await files("uploads")).toEqual([]);
  });

  it("keeps one row when the same file finishes twice at once", async () => {
    const { createUser, create, patch, metadataFor, rows, files } = await start();
    const bytes = await readFile(sample);
    const ana = await createUser("ana");
    const fields = metadataFor(bytes);
    const locations = await Promise.all(
      [1, 2].map(
        async () =>
          new URL(String((await create(ana, bytes.length, fields)).headers["location"])).pathname,
      ),
    );
    const results = await Promise.all(locations.map((location) => patch(ana, location, 0, bytes)));
    expect(results.map((result) => result.statusCode)).toEqual([204, 204]);
    expect(results[0]?.headers["media-id"]).toBe(results[1]?.headers["media-id"]);
    expect(rows()).toHaveLength(1);
    expect(await files("library")).toHaveLength(1);
  });

  it("does not let another user see or continue an upload, and needs a sign-in", async () => {
    const { app, createUser, create, metadataFor } = await start();
    const bytes = Buffer.from("not important");
    const ana = await createUser("ana");
    const ben = await createUser("ben");
    const created = await create(ana, bytes.length, metadataFor(bytes));
    const location = new URL(String(created.headers["location"])).pathname;
    for (const [authorization, expected] of [
      [ben, 404],
      [undefined, 401],
    ] as const) {
      const head = await app.inject({
        method: "HEAD",
        url: location,
        headers: { ...(authorization ? { authorization } : {}), "tus-resumable": "1.0.0" },
      });
      expect(head.statusCode).toBe(expected);
    }
  });

  it.each([
    ["a time without an offset", { taken_at: "2024-06-15T10:30:00" }],
    ["an unknown preset", { preset: "ultra" }],
    ["a width larger than its column", { width: "2147483648" }],
    ["a duration larger than its column", { duration_ms: "2147483648" }],
  ])("refuses %s with a 400 and creates no upload", async (_name, change) => {
    const { createUser, create, metadataFor, files } = await start();
    const bytes = Buffer.from("not important");
    const ana = await createUser("ana");
    const response = await create(ana, bytes.length, metadataFor(bytes, change));
    expect(response.statusCode).toBe(400);
    expect(await files("uploads")).toEqual([]);
  });

  it("stores the largest width, height and duration the columns hold", async () => {
    const { createUser, upload, metadataFor, rows } = await start();
    const bytes = await readFile(sample);
    const ana = await createUser("ana");
    const largest = "2147483647";
    const { last } = await upload(
      ana,
      bytes,
      metadataFor(bytes, { width: largest, height: largest, duration_ms: largest }),
    );
    expect(last.statusCode).toBe(204);
    expect(rows()).toMatchObject([
      { width: 2147483647, height: 2147483647, durationMs: 2147483647 },
    ]);
  });

  it("answers the duplicate check with null for a file the user does not have", async () => {
    const { createUser, check } = await start();
    const ana = await createUser("ana");
    const response = await check(ana, "c".repeat(64));
    expect(response.statusCode).toBe(200);
    expect(response.json()).toEqual({ mediaId: null });
  });

  it("does not show a file to a user who has not uploaded it", async () => {
    const { createUser, upload, check } = await start();
    const bytes = await readFile(sample);
    await upload(await createUser("ana"), bytes);
    expect((await check(await createUser("ben"), sha256(bytes))).json()).toEqual({ mediaId: null });
  });

  it("only reaches the upload id the route checked, wherever else an id appears in the URL", async () => {
    const { app, createUser, create, patch, metadataFor } = await start();
    const bytes = Buffer.from("x".repeat(100));
    const ana = await createUser("ana");
    const ben = await createUser("ben");
    const location = async (authorization: string, change: Record<string, string>) =>
      new URL(
        String(
          (await create(authorization, bytes.length, metadataFor(bytes, change))).headers[
            "location"
          ],
        ),
      ).pathname;
    const anas = await location(ana, { sha256: "1".repeat(64) });
    const bens = await location(ben, { sha256: "2".repeat(64) });
    const offsetOf = async (authorization: string, url: string) =>
      (
        await app.inject({
          method: "HEAD",
          url,
          headers: { authorization, "tus-resumable": "1.0.0" },
        })
      ).headers["upload-offset"];

    const written = await patch(ben, `${bens}?other=${anas}`, 0, bytes.subarray(0, 10));
    expect(written.statusCode).toBe(204);
    expect(await offsetOf(ana, anas)).toBe("0");
    expect(await offsetOf(ben, bens)).toBe("10");
    const head = await app.inject({
      method: "HEAD",
      url: `${bens}?other=${anas}`,
      headers: { authorization: ben, "tus-resumable": "1.0.0" },
    });
    expect(head.headers["upload-offset"]).toBe("10");
    expect((await patch(ben, `${anas}?other=${bens}`, 0, bytes)).statusCode).toBe(404);
    expect(await offsetOf(ana, anas)).toBe("0");
  });

  it("refuses a chunk sent as another content type with 415, unread", async () => {
    const { app, createUser, create, metadataFor } = await start();
    const bytes = Buffer.from("x".repeat(100));
    const ana = await createUser("ana");
    const created = await create(ana, bytes.length, metadataFor(bytes));
    const response = await app.inject({
      method: "PATCH",
      url: new URL(String(created.headers["location"])).pathname,
      headers: {
        authorization: ana,
        "tus-resumable": "1.0.0",
        "upload-offset": "0",
        "content-type": "application/json",
      },
      payload: '{"a":1}',
    });
    expect(response.statusCode).toBe(415);
    expect(response.json()).toMatchObject({ code: "unsupported_media_type" });
  });

  it("answers an offset conflict in the error shape as JSON", async () => {
    const { createUser, create, patch, metadataFor } = await start();
    const bytes = Buffer.from("x".repeat(100));
    const ana = await createUser("ana");
    const created = await create(ana, bytes.length, metadataFor(bytes));
    const response = await patch(
      ana,
      new URL(String(created.headers["location"])).pathname,
      5,
      bytes.subarray(5),
    );
    expect(response.statusCode).toBe(409);
    expect(response.headers["content-type"]).toContain("application/json");
    expect(response.json()).toMatchObject({
      code: "conflict",
      message: expect.any(String) as unknown,
    });
  });

  it("answers an unexpected failure with a generic message and lets the upload be retried", async () => {
    const { app, createUser, upload, patch, rows } = await start();
    const bytes = await readFile(sample);
    const ana = await createUser("ana");
    const failing = vi
      .spyOn(app.jobQueue, "enqueue")
      .mockRejectedValue(new Error("SELECT secret FROM internal_table"));
    const { last, location } = await upload(ana, bytes);
    expect(last.statusCode).toBe(500);
    expect(last.headers["content-type"]).toContain("application/json");
    expect(last.json()).toEqual({
      code: "internal_error",
      message: "Something went wrong on the server",
    });
    expect(last.body).not.toContain("SELECT");
    expect(rows()).toHaveLength(0);

    failing.mockRestore();
    const retried = await patch(ana, location, bytes.length, Buffer.alloc(0));
    expect(retried.statusCode).toBe(204);
    expect(rows()).toHaveLength(1);
  });

  it("counts the declared size of unfinished uploads towards the quota", async () => {
    const { createUser, create, metadataFor } = await start();
    const bytes = Buffer.from("x".repeat(100));
    const ana = await createUser("ana", 150);
    expect(
      (await create(ana, 100, metadataFor(bytes, { sha256: "1".repeat(64) }))).statusCode,
    ).toBe(201);
    expect(
      (await create(ana, 100, metadataFor(bytes, { sha256: "2".repeat(64) }))).statusCode,
    ).toBe(413);
  });

  it.each([
    ["a PATCH offset with a leading zero", "PATCH", { "upload-offset": "01" }],
    ["a creation request that asks to concatenate", "POST", { "upload-concat": "partial" }],
    ["a creation request with a deferred length", "POST", { "upload-defer-length": "1" }],
    ["a PATCH with a malformed deferred length", "PATCH", { "upload-defer-length": "2" }],
  ] as const)("answers %s with a 400 in the error shape as JSON", async (_name, method, extra) => {
    const { app, createUser, create, metadataFor } = await start();
    const bytes = Buffer.from("x".repeat(100));
    const ana = await createUser("ana");
    const created = await create(ana, bytes.length, metadataFor(bytes));
    const location = new URL(String(created.headers["location"])).pathname;
    const response = await app.inject({
      method,
      url: method === "POST" ? "/api/v1/uploads" : location,
      headers: {
        authorization: ana,
        "tus-resumable": "1.0.0",
        ...(method === "POST"
          ? { "upload-length": "100", "upload-metadata": encodeMetadata(metadataFor(bytes)) }
          : {}),
        ...(method === "PATCH"
          ? { "content-type": "application/offset+octet-stream", "upload-offset": "0" }
          : {}),
        ...extra,
      },
    });
    expect(response.statusCode).toBe(400);
    expect(response.headers["content-type"]).toContain("application/json");
    expect(response.json()).toMatchObject({ code: expect.any(String) as unknown });
  });
});

describe("start-up cleanup", () => {
  it("removes stale temporary files under library and cache, and keeps the rest", async () => {
    testApp = await createTestApp();
    const { dataDirectory, app } = testApp;
    await mkdir(join(dataDirectory, "library/ana/2024/06"), { recursive: true });
    await mkdir(join(dataDirectory, "cache/m1"), { recursive: true });
    const stale = [
      join(dataDirectory, "library/ana/2024/06/a.jpg.1234.tmp"),
      join(dataDirectory, "cache/m1/thumb.webp.5678.tmp"),
    ];
    const kept = join(dataDirectory, "library/ana/2024/06/a.jpg");
    await Promise.all([...stale, kept].map((file) => writeFile(file, "x")));
    await app.ready();
    for (const file of stale) await expect(stat(file)).rejects.toThrow();
    expect((await stat(kept)).isFile()).toBe(true);
  });
});
