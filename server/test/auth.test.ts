import { afterEach, describe, expect, it } from "vitest";
import { buildApp } from "../src/app.js";
import { loadConfig } from "../src/config/config.js";
import { createTestApp, type TestApp } from "./helpers/app.js";

let testApp: TestApp | undefined;

afterEach(async () => {
  await testApp?.close();
  testApp = undefined;
});

async function start(options?: Parameters<typeof createTestApp>[0]): Promise<TestApp> {
  testApp = await createTestApp(options);
  return testApp;
}

interface Tokens {
  accessToken: string;
  refreshToken: string;
  expiresInSeconds: number;
  userId: string;
  role: string;
}

async function login(app: TestApp["app"], username = "admin", password = "correct-horse") {
  return app.inject({
    method: "POST",
    url: "/api/v1/auth/login",
    payload: { username, password, deviceName: "Test phone" },
  });
}

describe("POST /auth/login", () => {
  it("returns tokens for the right password", async () => {
    const { app } = await start();
    const response = await login(app);
    expect(response.statusCode).toBe(200);
    expect(response.json<Tokens>()).toMatchObject({
      accessToken: expect.any(String) as unknown,
      refreshToken: expect.any(String) as unknown,
      expiresInSeconds: 900,
      role: "admin",
    });
  });

  it("answers the same 401 for a wrong password and an unknown user", async () => {
    const { app } = await start();
    const wrongPassword = await login(app, "admin", "wrong-password");
    const unknownUser = await login(app, "nobody", "wrong-password");
    expect(wrongPassword.statusCode).toBe(401);
    expect(unknownUser.statusCode).toBe(401);
    expect(wrongPassword.json()).toEqual(unknownUser.json());
    expect(wrongPassword.json<{ code: string }>().code).toBe("unauthorized");
  });

  it("answers 429 after repeated failed logins for one username", async () => {
    const { app } = await start();
    const statuses: number[] = [];
    for (let attempt = 0; attempt < 12; attempt += 1) {
      statuses.push((await login(app, "admin", "wrong-password")).statusCode);
    }
    expect(statuses.slice(0, 5)).toEqual([401, 401, 401, 401, 401]);
    expect(statuses.at(-1)).toBe(429);
    const blocked = await login(app, "admin", "correct-horse");
    expect(blocked.statusCode).toBe(429);
    expect(blocked.json<{ code: string }>().code).toBe("too_many_requests");
  });
});

describe("POST /auth/refresh and /auth/logout", () => {
  it("rotates the refresh token and refuses the old one", async () => {
    const { app } = await start();
    const first = (await login(app)).json<Tokens>();
    const refreshed = await app.inject({
      method: "POST",
      url: "/api/v1/auth/refresh",
      payload: { refreshToken: first.refreshToken },
    });
    expect(refreshed.statusCode).toBe(200);
    const second = refreshed.json<Tokens>();
    expect(second.refreshToken).not.toBe(first.refreshToken);

    const replay = await app.inject({
      method: "POST",
      url: "/api/v1/auth/refresh",
      payload: { refreshToken: first.refreshToken },
    });
    expect(replay.statusCode).toBe(401);
    const afterReplay = await app.inject({
      method: "POST",
      url: "/api/v1/auth/refresh",
      payload: { refreshToken: second.refreshToken },
    });
    expect(afterReplay.statusCode).toBe(401);
  });

  it("logout revokes the session", async () => {
    const { app } = await start();
    const tokens = (await login(app)).json<Tokens>();
    const loggedOut = await app.inject({
      method: "POST",
      url: "/api/v1/auth/logout",
      headers: { authorization: `Bearer ${tokens.accessToken}` },
      payload: { refreshToken: tokens.refreshToken },
    });
    expect(loggedOut.statusCode).toBe(204);
    const refresh = await app.inject({
      method: "POST",
      url: "/api/v1/auth/refresh",
      payload: { refreshToken: tokens.refreshToken },
    });
    expect(refresh.statusCode).toBe(401);
  });

  it("logout needs a valid access token", async () => {
    const { app } = await start();
    const tokens = (await login(app)).json<Tokens>();
    const response = await app.inject({
      method: "POST",
      url: "/api/v1/auth/logout",
      payload: { refreshToken: tokens.refreshToken },
    });
    expect(response.statusCode).toBe(401);
    expect(response.json<{ code: string }>().code).toBe("unauthorized");
  });
});

describe("first run", () => {
  it("stops with a message when there are no users and no admin variables", async () => {
    const created = await start({
      environment: { ADMIN_USERNAME: undefined, ADMIN_PASSWORD: undefined },
    });
    await expect(created.app.ready()).rejects.toThrow(/ADMIN_USERNAME and ADMIN_PASSWORD/);
  });

  it("ignores the admin variables once a user exists", async () => {
    const first = await start();
    await first.app.ready();
    await first.app.close();

    const again = buildApp(
      loadConfig({
        PUBLIC_URL: "http://localhost:3000",
        DATA_DIR: first.dataDirectory,
        DATABASE_URL: first.databasePath,
        ADMIN_USERNAME: "second",
        ADMIN_PASSWORD: "another-password",
      }),
    );
    try {
      expect((await login(again, "second", "another-password")).statusCode).toBe(401);
      expect((await login(again)).statusCode).toBe(200);
    } finally {
      await again.close();
    }
  });
});
