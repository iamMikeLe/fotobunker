import { afterEach, describe, expect, it } from "vitest";
import { media } from "../src/database/schema.sqlite.js";
import { createTestApp, type TestApp } from "./helpers/app.js";

let testApp: TestApp | undefined;

afterEach(async () => {
  await testApp?.close();
  testApp = undefined;
});

interface UserResponse {
  id: string;
  username: string;
  role: string;
  quotaBytes: number | null;
  disabledAt: string | null;
}

async function start() {
  testApp = await createTestApp();
  const { app } = testApp;
  const adminAuthorization = await testApp.adminAuthorization();
  const request = (method: "GET" | "POST" | "PATCH", url: string, payload?: object) =>
    app.inject({
      method,
      url: `/api/v1${url}`,
      headers: { authorization: adminAuthorization },
      ...(payload === undefined ? {} : { payload }),
    });
  const login = (username: string, password: string) =>
    app.inject({ method: "POST", url: "/api/v1/auth/login", payload: { username, password } });
  const createUser = async (username: string, extra: object = {}) => {
    const response = await request("POST", "/admin/users", {
      username,
      password: "a-long-password",
      ...extra,
    });
    return response.json<UserResponse>();
  };
  return { app, request, login, createUser, adminAuthorization };
}

describe("creating users", () => {
  it("lets a new user sign in, and lists them", async () => {
    const { request, login } = await start();
    const created = await request("POST", "/admin/users", {
      username: "ana",
      password: "a-long-password",
      quotaBytes: 5_000_000_000,
    });
    expect(created.statusCode).toBe(201);
    expect(created.json<UserResponse>()).toMatchObject({
      username: "ana",
      role: "user",
      quotaBytes: 5_000_000_000,
      disabledAt: null,
    });
    expect(created.body).not.toContain("a-long-password");
    expect((await login("ana", "a-long-password")).statusCode).toBe(200);

    const list = await request("GET", "/admin/users");
    const usernames = list.json<{ users: UserResponse[] }>().users.map((user) => user.username);
    expect(usernames).toEqual(expect.arrayContaining(["admin", "ana"]));
  });

  it("refuses a taken username, a bad username and a short password", async () => {
    const { request, createUser } = await start();
    await createUser("ana");
    const duplicate = await request("POST", "/admin/users", {
      username: "ana",
      password: "a-long-password",
    });
    expect(duplicate.statusCode).toBe(409);
    expect(duplicate.json<{ code: string }>().code).toBe("conflict");
    for (const body of [
      { username: "Ana", password: "a-long-password" },
      { username: "ana smith", password: "a-long-password" },
      { username: "bob", password: "short" },
    ]) {
      expect((await request("POST", "/admin/users", body)).statusCode).toBe(400);
    }
  });
});

describe("updating users", () => {
  it("revokes the sessions of a disabled user and lets them back in when enabled", async () => {
    const { app, request, login, createUser } = await start();
    const user = await createUser("ana");
    const tokens = (await login("ana", "a-long-password")).json<{
      accessToken: string;
      refreshToken: string;
    }>();

    const ownRoute = (accessToken: string) =>
      app.inject({
        method: "GET",
        url: "/api/v1/me/storage",
        headers: { authorization: `Bearer ${accessToken}` },
      });
    expect((await ownRoute(tokens.accessToken)).statusCode).toBe(501);

    const disabled = await request("PATCH", `/admin/users/${user.id}`, { disabled: true });
    expect((await ownRoute(tokens.accessToken)).statusCode).toBe(401);
    expect(disabled.statusCode).toBe(200);
    expect(disabled.json<UserResponse>().disabledAt).not.toBeNull();

    const refresh = await app.inject({
      method: "POST",
      url: "/api/v1/auth/refresh",
      payload: { refreshToken: tokens.refreshToken },
    });
    expect(refresh.statusCode).toBe(401);
    expect((await login("ana", "a-long-password")).statusCode).toBe(401);

    await request("PATCH", `/admin/users/${user.id}`, { disabled: false });
    expect((await login("ana", "a-long-password")).statusCode).toBe(200);
  });

  it("resets the password and revokes the old sessions", async () => {
    const { app, request, login, createUser } = await start();
    const user = await createUser("ana");
    const { refreshToken, accessToken } = (await login("ana", "a-long-password")).json<{
      refreshToken: string;
      accessToken: string;
    }>();

    const reset = await request("PATCH", `/admin/users/${user.id}`, {
      password: "another-long-password",
    });
    expect(reset.statusCode).toBe(200);
    const oldToken = await app.inject({
      method: "GET",
      url: "/api/v1/me/storage",
      headers: { authorization: `Bearer ${accessToken}` },
    });
    expect(oldToken.statusCode).toBe(401);
    expect((await login("ana", "a-long-password")).statusCode).toBe(401);
    expect((await login("ana", "another-long-password")).statusCode).toBe(200);
    const refresh = await app.inject({
      method: "POST",
      url: "/api/v1/auth/refresh",
      payload: { refreshToken },
    });
    expect(refresh.statusCode).toBe(401);
  });

  it("changes the quota and the role, and never the username", async () => {
    const { request, createUser } = await start();
    const user = await createUser("ana");
    const updated = await request("PATCH", `/admin/users/${user.id}`, {
      quotaBytes: 1000,
      role: "admin",
    });
    expect(updated.json<UserResponse>()).toMatchObject({
      username: "ana",
      quotaBytes: 1000,
      role: "admin",
    });
    const cleared = await request("PATCH", `/admin/users/${user.id}`, { quotaBytes: null });
    expect(cleared.json<UserResponse>().quotaBytes).toBeNull();
    const rename = await request("PATCH", `/admin/users/${user.id}`, { username: "bob" });
    expect(rename.statusCode).toBe(200);
    expect(rename.json<UserResponse>().username).toBe("ana");
  });

  it("answers 404 for an unknown user", async () => {
    const { request } = await start();
    const response = await request("PATCH", "/admin/users/3f2b7c1e-8d4a-4b6e-9c1d-2a5e7f0b9d11", {
      disabled: true,
    });
    expect(response.statusCode).toBe(404);
  });

  it("keeps at least one active admin", async () => {
    const { app, request, login, createUser } = await start();
    const admins = (await request("GET", "/admin/users")).json<{ users: UserResponse[] }>().users;
    const only = admins.find((user) => user.username === "admin");
    if (only === undefined) throw new Error("no admin");

    for (const change of [{ disabled: true }, { role: "user" }]) {
      const refused = await request("PATCH", `/admin/users/${only.id}`, change);
      expect(refused.statusCode).toBe(409);
    }

    const second = await createUser("second", { role: "admin" });
    expect((await request("PATCH", `/admin/users/${only.id}`, { disabled: true })).statusCode).toBe(
      200,
    );
    // The first admin's own sessions are gone now, so the last admin acts for themselves.
    const { accessToken } = (await login("second", "a-long-password")).json<{
      accessToken: string;
    }>();
    const last = await app.inject({
      method: "PATCH",
      url: `/api/v1/admin/users/${second.id}`,
      headers: { authorization: `Bearer ${accessToken}` },
      payload: { role: "user" },
    });
    expect(last.statusCode).toBe(409);
  });
});

describe("access", () => {
  it("answers 403 to a normal user on every admin route", async () => {
    const { app, request, login, createUser } = await start();
    const user = await createUser("ana");
    const { accessToken } = (await login("ana", "a-long-password")).json<{
      accessToken: string;
    }>();
    const routes = [
      { method: "GET", url: "/admin/users" },
      { method: "POST", url: "/admin/users" },
      { method: "PATCH", url: `/admin/users/${user.id}` },
      { method: "GET", url: "/admin/storage" },
    ] as const;
    for (const route of routes) {
      const response = await app.inject({
        method: route.method,
        url: `/api/v1${route.url}`,
        headers: { authorization: `Bearer ${accessToken}` },
        ...(route.method === "GET" ? {} : { payload: {} }),
      });
      expect(response.statusCode, `${route.method} ${route.url}`).toBe(403);
    }
    expect((await request("GET", "/admin/users")).statusCode).toBe(200);
  });
});

describe("storage report", () => {
  it("sums the media bytes per user and reports the free space", async () => {
    const { app, request, createUser } = await start();
    const ana = await createUser("ana", { quotaBytes: 9000 });
    const bob = await createUser("bob");
    if (app.database.dialect !== "sqlite") throw new Error("expected SQLite");
    const { db } = app.database;
    const row = (userId: string, name: string, bytes: number, originalBytes: number | null) => ({
      id: crypto.randomUUID(),
      userId,
      kind: "photo" as const,
      path: `${userId}/${name}.jpg`,
      sha256: name.padEnd(64, "0"),
      bytes,
      originalBytes,
      width: 1,
      height: 1,
      takenAt: new Date(),
      mime: "image/jpeg",
      createdAt: new Date(),
    });
    db.insert(media)
      .values([
        row(ana.id, "a", 100, 400),
        { ...row(ana.id, "b", 250, null), deletedAt: new Date() },
        row(bob.id, "c", 7, 7),
      ])
      .run();

    const response = await request("GET", "/admin/storage");
    expect(response.statusCode).toBe(200);
    const report = response.json<{
      totalUsedBytes: number;
      freeBytes: number;
      users: {
        username: string;
        usedBytes: number;
        savedBytes: number;
        quotaBytes: number | null;
      }[];
    }>();
    expect(report.totalUsedBytes).toBe(357);
    expect(report.freeBytes).toBeGreaterThan(0);
    const byName = Object.fromEntries(report.users.map((user) => [user.username, user]));
    expect(byName["ana"]).toMatchObject({ usedBytes: 350, savedBytes: 300, quotaBytes: 9000 });
    expect(byName["bob"]).toMatchObject({ usedBytes: 7, savedBytes: 0 });
    expect(byName["admin"]).toMatchObject({ usedBytes: 0, savedBytes: 0 });
  });
});
