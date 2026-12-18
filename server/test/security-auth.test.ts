import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { describeOnEachDatabase } from "./helpers/databases.js";
import type { TestApp } from "./helpers/app.js";
import { addUser } from "./helpers/library.js";

interface Tokens {
  accessToken: string;
  refreshToken: string;
}

describeOnEachDatabase("security: sign-in and tokens", (open) => {
  let testApp: TestApp | undefined;

  beforeEach(() => {
    vi.useFakeTimers({ toFake: ["Date"] });
  });

  afterEach(async () => {
    vi.useRealTimers();
    await testApp?.close();
    testApp = undefined;
  });

  async function start() {
    testApp = await open();
    await testApp.app.ready();
    const { app } = testApp;
    await addUser(app, "alice");
    const login = async (username = "alice", password = "test-password-1") =>
      app.inject({ method: "POST", url: "/api/v1/auth/login", payload: { username, password } });
    const signIn = async () => (await login()).json<Tokens>();
    const refresh = (refreshToken: string) =>
      app.inject({ method: "POST", url: "/api/v1/auth/refresh", payload: { refreshToken } });
    const listAlbums = (accessToken: string) =>
      app.inject({
        method: "GET",
        url: "/api/v1/albums",
        headers: { authorization: `Bearer ${accessToken}` },
      });
    return { app, login, signIn, refresh, listAlbums };
  }

  it("answers 401 to an access token after its 15 minutes, and 200 just before", async () => {
    const { signIn, listAlbums } = await start();
    const { accessToken } = await signIn();
    vi.setSystemTime(Date.now() + 14 * 60 * 1000);
    expect((await listAlbums(accessToken)).statusCode).toBe(200);
    vi.setSystemTime(Date.now() + 2 * 60 * 1000);
    const expired = await listAlbums(accessToken);
    expect(expired.statusCode).toBe(401);
    expect(expired.json<{ code: string }>().code).toBe("unauthorized");
  });

  it("answers 401 to malformed, tampered and foreign access tokens", async () => {
    const { signIn, listAlbums } = await start();
    const { accessToken } = await signIn();
    const [payload = "", signature = ""] = accessToken.split(".");
    const flipped = signature.startsWith("A") ? `B${signature.slice(1)}` : `A${signature.slice(1)}`;
    const attempts = [
      "",
      "x",
      "a.b.c",
      "....",
      `${payload}.`,
      `${payload}.${flipped}`,
      `${accessToken}extra`,
      // a refresh token is not an access token
      (await signIn()).refreshToken,
    ];
    for (const token of attempts) {
      expect((await listAlbums(token)).statusCode, token).toBe(401);
    }
  });

  it("rotates the refresh token, and a token used a second time revokes the session", async () => {
    const { signIn, refresh, listAlbums } = await start();
    const first = await signIn();
    const second = await refresh(first.refreshToken);
    expect(second.statusCode).toBe(200);
    const rotated = second.json<Tokens>();
    expect(rotated.refreshToken).not.toBe(first.refreshToken);
    expect((await listAlbums(rotated.accessToken)).statusCode).toBe(200);

    // The old token comes back (a stolen copy): refused, and the session is gone for everyone.
    expect((await refresh(first.refreshToken)).statusCode).toBe(401);
    expect((await refresh(rotated.refreshToken)).statusCode).toBe(401);
    expect((await listAlbums(rotated.accessToken)).statusCode).toBe(401);
  });

  it("answers 401 to a malformed refresh token and keeps other sessions working", async () => {
    const { signIn, refresh, listAlbums } = await start();
    const other = await signIn();
    for (const refreshToken of ["x", "a.b", "00000000-0000-0000-0000-000000000000.secret"]) {
      expect((await refresh(refreshToken)).statusCode, refreshToken).toBe(401);
    }
    expect((await listAlbums(other.accessToken)).statusCode).toBe(200);
  });

  it("limits sign-in attempts per username and address, and refuses even the right password then", async () => {
    const { login } = await start();
    // Adding the user signed in once already, so nine more attempts reach the limit of ten.
    for (let attempt = 0; attempt < 9; attempt += 1) {
      expect((await login("alice", "wrong-password")).statusCode).toBe(401);
    }
    const limited = await login("alice", "test-password-1");
    expect(limited.statusCode).toBe(429);
    expect(Number(limited.headers["retry-after"])).toBeGreaterThan(0);
    expect(limited.json<{ code: string }>().code).toBe("too_many_requests");
  });

  it("gives the same answer for an unknown user and a wrong password", async () => {
    const { login } = await start();
    const unknown = await login("nobody", "whatever-password");
    const wrong = await login("alice", "whatever-password");
    expect(unknown.statusCode).toBe(401);
    expect(unknown.json()).toEqual(wrong.json());
  });
});
