import { afterEach, expect, it } from "vitest";
import { describeOnEachDatabase } from "./helpers/databases.js";
import type { TestApp } from "./helpers/app.js";
import { addUser, seedMedia } from "./helpers/library.js";

const unknownId = "0b7a2c1e-6d52-4b57-9a77-0f3f5b1c9d10";

describeOnEachDatabase("security: who can reach what", (open) => {
  let testApp: TestApp | undefined;

  afterEach(async () => {
    await testApp?.close();
    testApp = undefined;
  });

  async function start() {
    testApp = await open();
    await testApp.app.ready();
    const { app } = testApp;
    const alice = await addUser(app, "alice");
    const bob = await addUser(app, "bob");
    const send = (
      user: { authorization: string },
      method: "GET" | "HEAD" | "POST" | "PATCH" | "DELETE",
      url: string,
      payload?: object,
    ) =>
      app.inject({
        method,
        url: `/api/v1${url}`,
        headers: { authorization: user.authorization },
        ...(payload === undefined ? {} : { payload }),
      });
    return { app, alice, bob, send, adminAuthorization: testApp.adminAuthorization };
  }

  it("answers 404 for another user's media on every media route", async () => {
    const { app, alice, bob, send } = await start();
    const { id } = await seedMedia(app, alice, { withCache: true });
    const requests: [Parameters<typeof send>[1], string][] = [
      ["GET", `/media/${id}/file`],
      ["HEAD", `/media/${id}/file`],
      ["GET", `/media/${id}/thumb`],
      ["HEAD", `/media/${id}/thumb`],
      ["GET", `/media/${id}/preview`],
      ["HEAD", `/media/${id}/preview`],
      ["DELETE", `/media/${id}`],
      ["POST", `/media/${id}/restore`],
    ];
    for (const [method, url] of requests) {
      expect((await send(bob, method, url)).statusCode, `${method} ${url}`).toBe(404);
    }
    // Nothing the other user did changed the item.
    expect((await send(alice, "GET", `/media/${id}/file`)).statusCode).toBe(200);
    const timeline = await send(bob, "GET", "/media");
    expect(timeline.json<{ items: unknown[] }>().items).toHaveLength(0);
    expect((await send(alice, "GET", `/media/${id}/file`)).statusCode).toBe(200);
  });

  it("skips another user's media when moving a selection to the trash", async () => {
    const { app, alice, bob, send } = await start();
    const { id } = await seedMedia(app, alice);
    const response = await send(bob, "POST", "/media/trash", { mediaIds: [id, unknownId] });
    expect(response.statusCode).toBe(204);
    const timeline = await send(alice, "GET", "/media");
    expect(timeline.json<{ items: unknown[] }>().items).toHaveLength(1);
  });

  it("does not reveal another user's file through the duplicate check or the trash", async () => {
    const { app, alice, bob, send } = await start();
    const { id, sha256 } = await seedMedia(app, alice);
    const own = await send(alice, "GET", `/media/check?sha256=${sha256}`);
    expect(own.json()).toEqual({ mediaId: id });
    const other = await send(bob, "GET", `/media/check?sha256=${sha256}`);
    expect(other.json()).toEqual({ mediaId: null });
    expect((await send(alice, "DELETE", `/media/${id}`)).statusCode).toBe(204);
    const aliceTrash = await send(alice, "GET", "/media/trash");
    expect(aliceTrash.json<{ items: { id: string }[] }>().items.map((item) => item.id)).toEqual([
      id,
    ]);
    const bobTrash = await send(bob, "GET", "/media/trash");
    expect(bobTrash.json<{ items: unknown[] }>().items).toEqual([]);
  });

  it("answers 404 for another user's albums, and for adding media that is not yours", async () => {
    const { app, alice, bob, send } = await start();
    const { id: mediaId } = await seedMedia(app, alice);
    const album = await send(alice, "POST", "/albums", { name: "Holiday" });
    const albumId = album.json<{ id: string }>().id;
    await send(alice, "POST", `/albums/${albumId}/media`, { mediaIds: [mediaId] });

    const requests: [Parameters<typeof send>[1], string, object?][] = [
      ["GET", `/albums/${albumId}`],
      ["PATCH", `/albums/${albumId}`, { name: "Mine now" }],
      ["DELETE", `/albums/${albumId}`],
      ["GET", `/albums/${albumId}/media`],
      ["POST", `/albums/${albumId}/media`, { mediaIds: [mediaId] }],
      ["POST", `/albums/${albumId}/media/remove`, { mediaIds: [mediaId] }],
    ];
    for (const [method, url, payload] of requests) {
      expect((await send(bob, method, url, payload)).statusCode, `${method} ${url}`).toBe(404);
    }
    // The batch remove is a real route: its 404 comes from the ownership check, like the others.
    const removal = await send(bob, "POST", `/albums/${albumId}/media/remove`, {
      mediaIds: [mediaId],
    });
    const read = await send(bob, "GET", `/albums/${albumId}`);
    expect(removal.json()).toEqual(read.json());
    const bobsAlbum = await send(bob, "POST", "/albums", { name: "Bob's" });
    const bobsAlbumId = bobsAlbum.json<{ id: string }>().id;
    const stolen = await send(bob, "POST", `/albums/${bobsAlbumId}/media`, { mediaIds: [mediaId] });
    expect(stolen.statusCode).toBe(404);
    const bobAlbums = await send(bob, "GET", "/albums");
    expect(bobAlbums.json<{ albums: { id: string }[] }>().albums.map((a) => a.id)).toEqual([
      bobsAlbumId,
    ]);
    // Alice's album is untouched.
    const kept = await send(alice, "GET", `/albums/${albumId}`);
    expect(kept.json()).toMatchObject({ name: "Holiday", mediaCount: 1 });
  });

  it("answers 404 for an unknown media or album id", async () => {
    const { alice, send } = await start();
    for (const url of [
      `/media/${unknownId}/file`,
      `/media/${unknownId}/thumb`,
      `/media/${unknownId}/preview`,
      `/albums/${unknownId}`,
    ]) {
      expect((await send(alice, "GET", url)).statusCode, url).toBe(404);
    }
  });

  it("answers 404 when another user asks about an upload", async () => {
    const { app, alice, bob } = await start();
    const created = await app.inject({
      method: "POST",
      url: "/api/v1/uploads",
      headers: {
        authorization: alice.authorization,
        "tus-resumable": "1.0.0",
        "upload-length": "10",
        "upload-metadata": [
          ["sha256", "0".repeat(64)],
          ["taken_at", "2024-06-15T10:30:00+02:00"],
          ["kind", "photo"],
          ["mime", "image/jpeg"],
          ["width", "10"],
          ["height", "10"],
          ["original_bytes", "20"],
        ]
          .map(([key, value]) => `${key ?? ""} ${Buffer.from(value ?? "").toString("base64")}`)
          .join(","),
      },
    });
    expect(created.statusCode).toBe(201);
    const location = new URL(String(created.headers["location"])).pathname;
    const headers = { authorization: bob.authorization, "tus-resumable": "1.0.0" };
    const head = await app.inject({ method: "HEAD", url: location, headers });
    expect(head.statusCode).toBe(404);
    const patch = await app.inject({
      method: "PATCH",
      url: location,
      headers: {
        ...headers,
        "upload-offset": "0",
        "content-type": "application/offset+octet-stream",
      },
      payload: Buffer.from("0123456789"),
    });
    expect(patch.statusCode).toBe(404);
    const own = await app.inject({
      method: "HEAD",
      url: location,
      headers: { authorization: alice.authorization, "tus-resumable": "1.0.0" },
    });
    expect(own.headers["upload-offset"]).toBe("0");
  });

  it("refuses admin routes to a user who is not an admin, and to nobody signed in", async () => {
    const { app, alice, adminAuthorization, send } = await start();
    const adminRoutes: [Parameters<typeof send>[1], string, object?][] = [
      ["GET", "/admin/users"],
      ["POST", "/admin/users", { username: "eve", password: "a-long-password", quotaBytes: null }],
      ["PATCH", `/admin/users/${alice.id}`, { role: "admin" }],
      ["GET", "/admin/settings"],
      ["PATCH", "/admin/settings", {}],
      ["GET", "/admin/storage"],
    ];
    for (const [method, url, payload] of adminRoutes) {
      expect((await send(alice, method, url, payload)).statusCode, `${method} ${url}`).toBe(403);
      const anonymous = await app.inject({ method, url: `/api/v1${url}`, payload });
      expect(anonymous.statusCode, `${method} ${url}`).toBe(401);
    }
    const admin = await app.inject({
      method: "GET",
      url: "/api/v1/admin/users",
      headers: { authorization: await adminAuthorization() },
    });
    expect(admin.statusCode).toBe(200);
  });

  it("has no sign-up route: only the admin adds users", async () => {
    const { app } = await start();
    for (const url of ["/auth/register", "/auth/signup", "/users", "/register", "/signup"]) {
      const response = await app.inject({
        method: "POST",
        url: `/api/v1${url}`,
        payload: { username: "eve", password: "a-long-password" },
      });
      expect(response.statusCode, url).toBe(404);
    }
    const document = (await app.inject({ method: "GET", url: "/api/v1/openapi.json" })).json<{
      paths: Record<string, Record<string, { security?: unknown[] }>>;
    }>();
    // The only operations that need no token are health, login and refresh.
    const publicOperations = Object.entries(document.paths).flatMap(([path, operations]) =>
      Object.entries(operations)
        .filter(([, operation]) => operation.security?.length === 0)
        .map(([method]) => `${method} ${path}`),
    );
    expect(publicOperations.sort()).toEqual([
      "get /api/v1/health",
      "post /api/v1/auth/login",
      "post /api/v1/auth/refresh",
    ]);
  });
});
