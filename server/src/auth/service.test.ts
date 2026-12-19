import { randomUUID } from "node:crypto";
import { describe, expect, it } from "vitest";
import type { NewSession, NewUser, Session, User } from "../database/types.js";
import { hashPassword } from "./passwords.js";
import { createAuthService } from "./service.js";
import type { SettingsStore } from "../settings/store.js";
import type { AuthStore } from "./store.js";

/** A store in memory, so the service's rules are tested without a database. */
function createMemoryStore(): AuthStore & { users: User[]; sessions: Session[] } {
  const users: User[] = [];
  const sessions: Session[] = [];
  return {
    users,
    sessions,
    countUsers: () => Promise.resolve(users.length),
    findUserByUsername: (username) => Promise.resolve(users.find((u) => u.username === username)),
    findUserById: (id) => Promise.resolve(users.find((u) => u.id === id)),
    insertUser: (user: NewUser) => {
      users.push({
        quotaBytes: null,
        disabledAt: null,
        removedAt: null,
        purgeStartedAt: null,
        ...user,
      });
      return Promise.resolve();
    },
    insertSession: (session: NewSession) => {
      sessions.push(session);
      return Promise.resolve();
    },
    findSession: (id) => Promise.resolve(sessions.find((s) => s.id === id)),
    rotateSession: (id, expectedHash, change) => {
      const session = sessions.find((s) => s.id === id && s.refreshTokenHash === expectedHash);
      if (session === undefined) return Promise.resolve(false);
      Object.assign(session, change);
      return Promise.resolve(true);
    },
    deleteSession: (id, userId) => {
      const index = sessions.findIndex((s) => s.id === id && (userId ?? s.userId) === s.userId);
      if (index >= 0) sessions.splice(index, 1);
      return Promise.resolve();
    },
    deleteExpiredSessions: (now) => {
      const before = sessions.length;
      sessions.splice(0, sessions.length, ...sessions.filter((s) => s.expiresAt > now));
      return Promise.resolve(before - sessions.length);
    },
  };
}

/** A settings store in memory; only what the auth service uses is real. */
function createMemorySettings(): SettingsStore {
  const values = new Map<string, string>();
  return {
    get: (key) => Promise.resolve(values.get(key)),
    set: (key, value) => {
      values.set(key, value);
      return Promise.resolve();
    },
    setIfMissing: (key, value) => {
      if (!values.has(key)) values.set(key, value);
      return Promise.resolve(values.get(key) ?? value);
    },
  };
}

async function setup(now = () => new Date("2026-01-01T00:00:00Z")) {
  const store = createMemoryStore();
  await store.insertUser({
    id: randomUUID(),
    username: "ada",
    passwordHash: await hashPassword("correct-horse"),
    role: "user",
    createdAt: now(),
  });
  const service = createAuthService({ store, settings: createMemorySettings(), now });
  await service.start();
  return { store, service };
}

describe("refresh token rotation", () => {
  it("refuses the old refresh token after a refresh, and the new one still works", async () => {
    const { service } = await setup();
    const first = await service.login("ada", "correct-horse", "Pixel");
    if (first === undefined) throw new Error("login failed");

    const second = await service.refresh(first.refreshToken);
    expect(second?.refreshToken).not.toBe(first.refreshToken);

    expect(await service.refresh(first.refreshToken)).toBeUndefined();
  });

  it("revokes the session when an old refresh token is replayed", async () => {
    const { service, store } = await setup();
    const first = await service.login("ada", "correct-horse", "Pixel");
    if (first === undefined) throw new Error("login failed");
    const second = await service.refresh(first.refreshToken);
    if (second === undefined) throw new Error("refresh failed");

    await service.refresh(first.refreshToken);

    expect(store.sessions).toHaveLength(0);
    expect(await service.refresh(second.refreshToken)).toBeUndefined();
    expect(await service.authenticate(second.accessToken)).toBeUndefined();
  });

  it("refuses a malformed or unknown refresh token", async () => {
    const { service } = await setup();
    expect(await service.refresh("nonsense")).toBeUndefined();
    expect(await service.refresh(`${randomUUID()}.abc`)).toBeUndefined();
  });

  it("refuses an expired session", async () => {
    let current = new Date("2026-01-01T00:00:00Z");
    const { service } = await setup(() => current);
    const tokens = await service.login("ada", "correct-horse", "Pixel");
    if (tokens === undefined) throw new Error("login failed");
    current = new Date("2027-01-01T00:00:00Z");
    expect(await service.refresh(tokens.refreshToken)).toBeUndefined();
  });

  it("refuses a disabled user", async () => {
    const { service, store } = await setup();
    const tokens = await service.login("ada", "correct-horse", "Pixel");
    if (tokens === undefined) throw new Error("login failed");
    const user = store.users[0];
    if (user === undefined) throw new Error("no user");
    user.disabledAt = new Date();

    expect(await service.refresh(tokens.refreshToken)).toBeUndefined();
    expect(await service.authenticate(tokens.accessToken)).toBeUndefined();
    expect(await service.login("ada", "correct-horse", "Pixel")).toBeUndefined();
  });
});

describe("access tokens", () => {
  it("identify the user and expire after 15 minutes", async () => {
    let current = new Date("2026-01-01T00:00:00Z");
    const { service } = await setup(() => current);
    const tokens = await service.login("ada", "correct-horse", "Pixel");
    if (tokens === undefined) throw new Error("login failed");
    expect(tokens.expiresInSeconds).toBe(900);

    expect((await service.authenticate(tokens.accessToken))?.user.username).toBe("ada");
    current = new Date("2026-01-01T00:16:00Z");
    expect(await service.authenticate(tokens.accessToken)).toBeUndefined();
  });

  it("are refused when altered", async () => {
    const { service } = await setup();
    const tokens = await service.login("ada", "correct-horse", "Pixel");
    if (tokens === undefined) throw new Error("login failed");
    const [version = "", payload = "", signature = ""] = tokens.accessToken.split(".");
    const forged = Buffer.from(
      JSON.stringify({ sub: randomUUID(), sid: randomUUID(), exp: 9e12 }),
    ).toString("base64url");
    expect(await service.authenticate(`${version}.${forged}.${signature}`)).toBeUndefined();
    expect(await service.authenticate(`${version}.${payload}.AAAA`)).toBeUndefined();
  });

  it("stop working after logout", async () => {
    const { service, store } = await setup();
    const tokens = await service.login("ada", "correct-horse", "Pixel");
    const userId = store.users[0]?.id;
    if (tokens === undefined || userId === undefined) throw new Error("setup failed");

    const session = store.sessions[0];
    if (session === undefined) throw new Error("no session");
    await service.logout(userId, session.id, tokens.refreshToken);

    expect(await service.authenticate(tokens.accessToken)).toBeUndefined();
    expect(await service.refresh(tokens.refreshToken)).toBeUndefined();
  });
});

describe("startup", () => {
  it("fails, and can be retried, when the signing key cannot be stored", async () => {
    const store = createMemoryStore();
    const settings = createMemorySettings();
    const setIfMissing = settings.setIfMissing;
    settings.setIfMissing = () => Promise.reject(new Error("database is down"));
    const service = createAuthService({ store, settings });

    await expect(service.start()).rejects.toThrow("database is down");

    settings.setIfMissing = setIfMissing;
    await service.start();
    expect(await service.authenticate("v1.x.y")).toBeUndefined();
  });

  it("refuses to authenticate before it was started", async () => {
    const service = createAuthService({
      store: createMemoryStore(),
      settings: createMemorySettings(),
    });
    await expect(service.authenticate("v1.x.y")).rejects.toThrow("not started");
  });
});

describe("usernames", () => {
  it("are matched without regard to case", async () => {
    const { service } = await setup();
    expect(await service.login(" ADA ", "correct-horse", "Pixel")).toBeDefined();
  });
});
