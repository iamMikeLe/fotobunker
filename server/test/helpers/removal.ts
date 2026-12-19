import { vi } from "vitest";
import { writeFile } from "node:fs/promises";
import { join } from "node:path";
import type { FastifyInstance } from "fastify";
import { createLibraryStore } from "../../src/media/library-store.js";
import { createJobStore } from "../../src/processing/store.js";
import { removeUploadsOf } from "../../src/uploads/user-uploads.js";
import { purgeRemovedUsers, type PurgeOptions } from "../../src/users/purge.js";
import { createPurgeStore } from "../../src/users/purge-store.js";
import { createUserStore } from "../../src/users/store.js";
import type { TestApp } from "./app.js";
import type { OpenTestApp } from "./databases.js";
import { addUser, seedMedia, type TestUser } from "./library.js";

export const day = 24 * 60 * 60 * 1000;

export const start = new Date("2026-03-01T12:00:00Z");
export const after = (days: number) => new Date(start.getTime() + days * day);
export const opened: TestApp[] = [];

/** Call from `afterEach`: puts the real clock back and closes the apps. */
export async function closeOpened() {
  vi.useRealTimers();
  for (const testApp of opened.splice(0).reverse()) await testApp.close();
}

export interface UserResponse {
  id: string;
  removedAt: string | null;
  deletesAt: string | null;
  disabledAt: string | null;
}

export async function setup(open: OpenTestApp) {
  const testApp = await open();
  opened.push(testApp);
  const { app } = testApp;
  await app.ready();
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(start);
  const admin = await testApp.adminAuthorization();
  const ana = await addUser(app, "ana");
  const bo = await addUser(app, "bo");
  const call = async (
    method: "GET" | "POST" | "PATCH" | "DELETE",
    url: string,
    authorization?: string,
    payload?: object,
  ) => {
    // A fresh sign-in each time: the tests move the clock by days, which expires every token.
    const bearer = authorization ?? (await testApp.adminAuthorization());
    return app.inject({
      method,
      url: `/api/v1${url}`,
      headers: { authorization: bearer },
      ...(payload === undefined ? {} : { payload }),
    });
  };
  const login = (username: string, password = "test-password-1") =>
    app.inject({ method: "POST", url: "/api/v1/auth/login", payload: { username, password } });
  const remove = (user: TestUser, authorization?: string) =>
    call("DELETE", `/admin/users/${user.id}`, authorization);
  const restore = (user: TestUser, authorization?: string) =>
    call("POST", `/admin/users/${user.id}/restore`, authorization);
  return { testApp, app, admin, ana, bo, call, login, remove, restore };
}

/** Runs the final deletion at `now`, with the app's own database and storage. */
export function purgeAt(
  app: FastifyInstance,
  now: Date,
  overrides: Partial<PurgeOptions> = {},
): Promise<number> {
  return purgeRemovedUsers({
    store: createPurgeStore(app.database),
    storage: app.storage,
    removeUploads: (userId) => removeUploadsOf(join(app.config.dataDirectory, "uploads"), userId),
    now,
    onFailed: () => undefined,
    ...overrides,
  });
}

/** What a user has: two items with thumbnails, a trashed one, an album, a queued job and an unfinished upload. */
export async function fillLibrary(app: FastifyInstance, user: TestUser, uploadId: string) {
  const first = await seedMedia(app, user, { withCache: true });
  const second = await seedMedia(app, user, { withCache: true });
  const trashed = await seedMedia(app, user, { withCache: true });
  const headers = { authorization: user.authorization };
  await app.inject({ method: "DELETE", url: `/api/v1/media/${trashed.id}`, headers });
  const album = await app.inject({
    method: "POST",
    url: "/api/v1/albums",
    headers,
    payload: { name: "Holiday" },
  });
  const albumId = album.json<{ id: string }>().id;
  await app.inject({
    method: "POST",
    url: `/api/v1/albums/${albumId}/media`,
    headers,
    payload: { mediaIds: [first.id] },
  });
  await createJobStore(app.database).insert({
    id: `job-${first.id}`,
    type: "photo-derivatives",
    payload: { mediaId: first.id },
    runAfter: new Date("2100-01-01T00:00:00Z"),
  });
  const uploads = join(app.config.dataDirectory, "uploads");
  await writeFile(join(uploads, uploadId), "partial");
  await writeFile(
    join(uploads, `${uploadId}.json`),
    JSON.stringify({ id: uploadId, size: 100, offset: 7, metadata: { user_id: user.id } }),
  );
  return { items: [first, second, trashed], trashed, albumId, uploadId, jobId: `job-${first.id}` };
}

/** Which of the library's parts still exist. */
export async function whatIsLeft(
  app: FastifyInstance,
  user: TestUser,
  library: Awaited<ReturnType<typeof fillLibrary>>,
) {
  const files: string[] = [];
  for (const item of library.items) {
    for (const key of [item.path, `cache/${item.id}/thumb.webp`, `cache/${item.id}/preview.webp`]) {
      if ((await app.storage.stat(key)) !== undefined) files.push(key);
    }
  }
  const rows = (
    await Promise.all(
      library.items.map((item) => createLibraryStore(app.database).find(user.id, item.id)),
    )
  ).filter((row) => row !== undefined);
  const albums = await app.inject({
    method: "GET",
    url: "/api/v1/albums",
    headers: { authorization: user.authorization },
  });
  const job = await createJobStore(app.database).mediaJobState(library.items[0]?.id ?? "", [
    "photo-derivatives",
  ]);
  const { readdir } = await import("node:fs/promises");
  const uploads = (await readdir(join(app.config.dataDirectory, "uploads"))).filter((name) =>
    name.startsWith(library.uploadId),
  );
  return {
    files,
    rows: rows.length,
    albumsStatus: albums.statusCode,
    job,
    uploads,
    userExists: (await createUserStore(app.database).findUserById(user.id)) !== undefined,
  };
}
