import { afterEach, expect, it, vi } from "vitest";
import { retainedSince } from "../src/media/trash.js";
import { createLibraryStore } from "../src/media/library-store.js";
import { createUserStore } from "../src/users/store.js";
import { createPurgeStore } from "../src/users/purge-store.js";
import { purgeExpiredMedia } from "../src/media/trash.js";
import { binCutoff } from "../src/users/removal.js";
import { describeOnEachDatabase, type OpenTestApp } from "./helpers/databases.js";
import type { TestApp } from "./helpers/app.js";
import { addUser, seedMedia, type TestUser } from "./helpers/library.js";
import { day, fillLibrary, purgeAt, whatIsLeft } from "./helpers/removal.js";

const start = new Date("2026-03-01T12:00:00Z");
const after = (days: number) => new Date(start.getTime() + days * day);
const opened: TestApp[] = [];

afterEach(async () => {
  vi.useRealTimers();
  for (const testApp of opened.splice(0).reverse()) await testApp.close();
});

interface UserResponse {
  id: string;
  removedAt: string | null;
  deletesAt: string | null;
  disabledAt: string | null;
}

async function setup(open: OpenTestApp) {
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

describeOnEachDatabase("removing a user", (open) => {
  it("signs them out, blocks sign-in, keeps the name and the bytes, and lists them with the date", async () => {
    const { app, admin, ana, call, login, remove } = await setup(open);
    await seedMedia(app, ana);
    const wrong = await login("ana", "not-the-password");

    const removed = await remove(ana);

    expect(removed.statusCode).toBe(200);
    expect(removed.json<UserResponse>()).toMatchObject({
      removedAt: start.toISOString(),
      deletesAt: after(30).toISOString(),
    });
    const refused = await login("ana");
    expect(refused.statusCode).toBe(wrong.statusCode);
    expect(refused.body).toBe(wrong.body);
    expect((await call("GET", "/media", ana.authorization)).statusCode).toBe(401);
    const taken = await call("POST", "/admin/users", admin, {
      username: "ana",
      password: "a-long-password",
    });
    expect(taken.statusCode).toBe(409);
    const list = await call("GET", "/admin/users");
    const listed = list.json<{ users: (UserResponse & { username: string })[] }>().users;
    expect(listed.find((user) => user.username === "ana")?.removedAt).toBe(start.toISOString());
    const storage = await call("GET", "/admin/storage");
    expect(storage.json<{ totalUsedBytes: number }>().totalUsedBytes).toBe(10);
    expect(
      (await call("PATCH", `/admin/users/${ana.id}`, admin, { quotaBytes: 5 })).statusCode,
    ).toBe(409);
  });

  it("refuses a non-admin, the own account, a second removal, and an unknown user", async () => {
    const { admin, ana, bo, call, remove } = await setup(open);
    expect((await remove(bo, ana.authorization)).statusCode).toBe(403);
    const self = await call("GET", "/admin/users");
    const adminId = self
      .json<{ users: { id: string; username: string }[] }>()
      .users.find((user) => user.username === "admin")?.id;
    expect((await call("DELETE", `/admin/users/${adminId ?? ""}`, admin)).statusCode).toBe(409);
    // With a second admin around, removing yourself is still refused, for its own sake.
    const root = await call("POST", "/admin/users", admin, {
      username: "root",
      password: "a-long-password",
      role: "admin",
    });
    const rootLogin = await call("POST", "/auth/login", "Bearer none", {
      username: "root",
      password: "a-long-password",
    });
    expect(rootLogin.statusCode).toBe(200);
    const rootToken = `Bearer ${rootLogin.json<{ accessToken: string }>().accessToken}`;
    expect(
      (await call("DELETE", `/admin/users/${root.json<UserResponse>().id}`, rootToken)).statusCode,
    ).toBe(409);
    expect((await call("GET", "/admin/users", rootToken)).statusCode).toBe(200);
    expect((await remove(bo)).statusCode).toBe(200);
    expect((await remove(bo)).statusCode).toBe(409);
    expect(
      (await call("DELETE", `/admin/users/${"0".repeat(8)}-0000-4000-8000-000000000000`))
        .statusCode,
    ).toBe(404);
  });

  it("refuses the last active admin, also when two admins remove each other at once", async () => {
    const { app, admin, call } = await setup(open);
    const second = await call("POST", "/admin/users", admin, {
      username: "root",
      password: "a-long-password",
      role: "admin",
    });
    const secondLogin = await app.inject({
      method: "POST",
      url: "/api/v1/auth/login",
      payload: { username: "root", password: "a-long-password" },
    });
    const rootToken = `Bearer ${secondLogin.json<{ accessToken: string }>().accessToken}`;
    const adminId = (await call("GET", "/admin/users"))
      .json<{ users: { id: string; username: string }[] }>()
      .users.find((user) => user.username === "admin")?.id;

    const results = await Promise.all([
      call("DELETE", `/admin/users/${second.json<UserResponse>().id}`, admin),
      call("DELETE", `/admin/users/${adminId ?? ""}`, rootToken),
    ]);

    expect(results.map((result) => result.statusCode).sort()).toEqual([200, 409]);
    const active = (await createUserStore(app.database).listUsers()).filter(
      (user) => user.role === "admin" && user.removedAt === null,
    );
    expect(active).toHaveLength(1);
    // Straight at the store: the only active admin cannot be removed by anybody else.
    const remaining = active[0];
    const outcome = await createUserStore(app.database).removeUser(
      remaining?.id ?? "",
      "someone-else",
      new Date(),
    );
    expect(outcome).toBe("last_admin");
  });
});

describeOnEachDatabase("restoring a user", (open) => {
  it("brings back photos, albums and trash, with the trash days that were left", async () => {
    const { app, ana, bo, call, remove, restore, login } = await setup(open);
    const library = await fillLibrary(app, ana, "a".repeat(32));
    const trashedAt = (await createLibraryStore(app.database).find(ana.id, library.trashed.id))
      ?.deletedAt;
    expect(trashedAt?.getTime()).toBe(start.getTime());
    vi.setSystemTime(after(10));
    await remove(ana);
    await call("PATCH", `/admin/users/${bo.id}`, undefined, { disabled: true });
    vi.setSystemTime(after(25));

    const restored = await restore(ana);

    expect(restored.statusCode).toBe(200);
    expect(restored.json<UserResponse>().removedAt).toBeNull();
    const signedIn = await login("ana");
    expect(signedIn.statusCode).toBe(200);
    const token = `Bearer ${signedIn.json<{ accessToken: string }>().accessToken}`;
    expect((await call("GET", "/albums", token)).json<{ albums: unknown[] }>().albums).toHaveLength(
      1,
    );
    expect((await call("GET", "/media", token)).json<{ items: unknown[] }>().items).toHaveLength(2);
    const trash = await call("GET", "/media/trash", token);
    expect(trash.json<{ items: { id: string }[] }>().items.map((item) => item.id)).toEqual([
      library.trashed.id,
    ]);
    // Trashed on day 0, in the bin from day 10 to 25: it has 25 - 15 = 10 trash days gone, so 20 left.
    const row = await createLibraryStore(app.database).find(ana.id, library.trashed.id);
    expect(row?.deletedAt?.getTime()).toBe(after(15).getTime());
    expect((await whatIsLeft(app, ana, library)).files).toHaveLength(9);
  });

  it("keeps a user who was disabled disabled", async () => {
    const { bo, call, remove, restore, login } = await setup(open);
    await call("PATCH", `/admin/users/${bo.id}`, undefined, { disabled: true });
    await remove(bo);

    const restored = await restore(bo);

    expect(restored.json<UserResponse>().disabledAt).not.toBeNull();
    expect((await login("bo")).statusCode).toBe(401);
  });

  it("refuses a user who is not removed, one past the 30 days, and a non-admin", async () => {
    const { ana, bo, remove, restore } = await setup(open);
    expect((await restore(ana)).statusCode).toBe(409);
    await remove(ana);
    expect((await restore(ana, bo.authorization)).statusCode).toBe(403);
    vi.setSystemTime(new Date(after(30).getTime() + 1));
    expect((await restore(ana)).statusCode).toBe(409);
  });

  it("keeps the trash of a user in the bin out of the trash sweep, and sweeps it after the restore", async () => {
    const { app, ana, bo, remove, restore } = await setup(open);
    const old = await seedMedia(app, ana);
    const others = await seedMedia(app, bo);
    const library = createLibraryStore(app.database);
    await library.moveToTrash(ana.id, old.id, start);
    await library.moveToTrash(bo.id, others.id, start);
    vi.setSystemTime(after(20));
    await remove(ana);
    const sweepAt = after(31);

    await purgeExpiredMedia({ library, storage: app.storage, now: sweepAt });

    expect((await library.find(ana.id, old.id))?.id).toBe(old.id);
    expect(await app.storage.stat(old.path)).toBeDefined();
    expect(await library.find(bo.id, others.id)).toBeUndefined();
    vi.setSystemTime(after(25));
    await restore(ana);
    expect((await library.find(ana.id, old.id))?.deletedAt?.getTime()).toBe(after(5).getTime());
    expect(retainedSince(after(25)).getTime()).toBeLessThan(after(25).getTime());
  });
});

describeOnEachDatabase("deleting a removed user for good", (open) => {
  it("deletes nothing the day before and everything of that user the day after, and nothing of another user", async () => {
    const { app, ana, bo, remove, call, admin } = await setup(open);
    const anas = await fillLibrary(app, ana, "a".repeat(32));
    const bos = await fillLibrary(app, bo, "b".repeat(32));
    await remove(ana);
    const beforeAna = await whatIsLeft(app, ana, anas);

    expect(await purgeAt(app, new Date(after(30).getTime() - day))).toBe(0);
    expect(await whatIsLeft(app, ana, anas)).toEqual(beforeAna);

    expect(await purgeAt(app, new Date(after(30).getTime() + day))).toBe(1);

    expect(await whatIsLeft(app, ana, anas)).toEqual({
      files: [],
      rows: 0,
      albumsStatus: 401,
      job: "none",
      uploads: [],
      userExists: false,
    });
    const bosLeft = await whatIsLeft(app, bo, bos);
    expect(bosLeft).toMatchObject({ rows: 3, albumsStatus: 200, job: "active", userExists: true });
    expect(bosLeft.files).toHaveLength(9);
    expect(bosLeft.uploads).toHaveLength(2);
    const list = await call("GET", "/admin/users", admin);
    expect(
      list.json<{ users: { username: string }[] }>().users.map((user) => user.username),
    ).not.toContain("ana");
    const reused = await call("POST", "/admin/users", admin, {
      username: "ana",
      password: "a-long-password",
    });
    expect(reused.statusCode).toBe(201);
  });

  it("deletes a library of many items in batches", async () => {
    const { app, ana, remove } = await setup(open);
    const items = [];
    for (let index = 0; index < 230; index += 1) items.push(await seedMedia(app, ana));
    await remove(ana);

    await purgeAt(app, after(31));

    for (const item of items) expect(await app.storage.stat(item.path)).toBeUndefined();
    expect(await createUserStore(app.database).findUserById(ana.id)).toBeUndefined();
  });

  it("finishes later after a failure at any step, and never leaves a file without its row", async () => {
    const steps = [
      "claim",
      "deleteSessions",
      "listMedia",
      "deleteMedia",
      "deleteAlbums",
      "deleteUser",
    ] as const;
    for (const step of steps) {
      const { app, ana, remove } = await setup(open);
      const library = await fillLibrary(app, ana, "c".repeat(32));
      await remove(ana);
      const broken = {
        ...createPurgeStore(app.database),
        [step]: () => Promise.reject(new Error("stopped here")),
      };
      const failures: string[] = [];

      await purgeAt(app, after(31), {
        store: broken,
        onFailed: (id) => failures.push(id),
      });

      expect(failures).toEqual([ana.id]);
      expect((await createUserStore(app.database).findUserById(ana.id))?.removedAt).not.toBeNull();
      await purgeAt(app, after(31));
      expect(await whatIsLeft(app, ana, library)).toMatchObject({
        files: [],
        rows: 0,
        userExists: false,
        uploads: [],
      });
      await opened.pop()?.close();
    }
  });

  it("finishes after a file or an upload step fails, with every file still owned by a row", async () => {
    const { app, ana, remove } = await setup(open);
    const library = await fillLibrary(app, ana, "d".repeat(32));
    await remove(ana);
    const original = app.storage.delete.bind(app.storage);
    let calls = 0;
    app.storage.delete = (key) => {
      calls += 1;
      return calls === 5
        ? Promise.reject(Object.assign(new Error(`no ${key}`), { code: "EIO" }))
        : original(key);
    };
    const reported: (string | undefined)[] = [];

    await purgeAt(app, after(31), { onFailed: (_id, code) => reported.push(code) });

    expect(reported).toEqual(["EIO"]);
    const partial = await whatIsLeft(app, ana, library);
    expect(partial.userExists).toBe(true);
    // Whatever the failure left on disk still has its row, so a later run can find it.
    const rows = createLibraryStore(app.database);
    for (const item of library.items) {
      if ((await app.storage.stat(item.path)) !== undefined) {
        expect(await rows.find(ana.id, item.id)).toBeDefined();
      }
    }
    app.storage.delete = original;
    await purgeAt(app, after(31));
    expect(await whatIsLeft(app, ana, library)).toMatchObject({
      files: [],
      rows: 0,
      userExists: false,
    });
  });

  it("goes on with the other users when one fails", async () => {
    const { app, ana, bo, remove } = await setup(open);
    const anas = await fillLibrary(app, ana, "e".repeat(32));
    const bos = await fillLibrary(app, bo, "f".repeat(32));
    await remove(ana);
    await remove(bo);
    const original = app.storage.delete.bind(app.storage);
    app.storage.delete = (key) =>
      anas.items.some((item) => key.includes(item.id))
        ? Promise.reject(new Error("broken"))
        : original(key);

    expect(await purgeAt(app, after(31))).toBe(1);

    expect((await whatIsLeft(app, bo, bos)).userExists).toBe(false);
    expect((await whatIsLeft(app, ana, anas)).userExists).toBe(true);
  });

  it("lets exactly one of a restore and the start of the deletion win", async () => {
    const { app, ana, bo, remove, restore } = await setup(open);
    await seedMedia(app, ana);
    await seedMedia(app, bo);
    await remove(ana);
    await remove(bo);
    const purge = createPurgeStore(app.database);
    const cutoff = binCutoff(after(31));

    // The deletion starts first: the restore is refused and the library stays on its way out.
    expect(await purge.claim(ana.id, cutoff, after(31))).toBe(true);
    vi.setSystemTime(after(29));
    expect((await restore(ana)).statusCode).toBe(409);
    expect((await createUserStore(app.database).findUserById(ana.id))?.removedAt).not.toBeNull();

    // The restore comes first: nothing can claim the user, and a restore leaves the files alone.
    expect((await restore(bo)).statusCode).toBe(200);
    expect(await purge.claim(bo.id, cutoff, after(31))).toBe(false);
    await purgeAt(app, after(31));
    expect((await createUserStore(app.database).findUserById(bo.id))?.id).toBe(bo.id);
    expect(await createLibraryStore(app.database).listTimeline(bo.id, { limit: 10 })).toHaveLength(
      1,
    );
  });

  it("touches nothing of a user who is not removed and claimed, or of another user", async () => {
    const { app, ana, bo, remove } = await setup(open);
    const anas = await seedMedia(app, ana);
    const bos = await seedMedia(app, bo);
    const purge = createPurgeStore(app.database);
    const library = createLibraryStore(app.database);

    // Active, then removed but not claimed: every step does nothing.
    for (let round = 0; round < 2; round += 1) {
      expect(await purge.listMedia(ana.id, 10)).toEqual([]);
      await purge.deleteMedia(ana.id, [anas.id, bos.id]);
      await purge.deleteAlbums(ana.id);
      expect(await purge.deleteUser(ana.id)).toBe(false);
      expect(await library.find(ana.id, anas.id)).toBeDefined();
      await remove(ana);
    }
    // Removed less than 30 days before the cutoff: cannot be claimed.
    expect(await purge.claim(ana.id, binCutoff(after(10)), after(10))).toBe(false);
    // Claimed: only the claimed user's own rows go, even when another user's id is given.
    await purge.claim(ana.id, binCutoff(after(31)), after(31));
    await purge.deleteMedia(ana.id, [anas.id, bos.id]);
    expect(await library.find(ana.id, anas.id)).toBeUndefined();
    expect(await library.find(bo.id, bos.id)).toBeDefined();
  });

  it("never deletes a user's row while media rows are left", async () => {
    const { app, ana, remove } = await setup(open);
    await seedMedia(app, ana);
    await remove(ana);
    const purge = createPurgeStore(app.database);
    await purge.claim(ana.id, binCutoff(after(31)), after(31));

    expect(await purge.deleteUser(ana.id)).toBe(false);
  });
});
