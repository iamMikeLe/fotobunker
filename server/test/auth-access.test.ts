import { randomUUID } from "node:crypto";
import { eq } from "drizzle-orm";
import { afterEach, describe, expect, it } from "vitest";
import { hashPassword } from "../src/auth/passwords.js";
import { createAuthStore } from "../src/auth/store.js";
import { users } from "../src/database/schema.sqlite.js";
import { createTestApp, type TestApp } from "./helpers/app.js";

let testApp: TestApp | undefined;

afterEach(async () => {
  await testApp?.close();
  testApp = undefined;
});

async function start() {
  testApp = await createTestApp();
  await testApp.app.ready();
  const { app } = testApp;
  const store = createAuthStore(app.database);
  await store.insertUser({
    id: randomUUID(),
    username: "ordinary",
    passwordHash: await hashPassword("ordinary-password"),
    role: "user",
    createdAt: new Date(),
  });
  const userLogin = await app.inject({
    method: "POST",
    url: "/api/v1/auth/login",
    payload: { username: "ordinary", password: "ordinary-password" },
  });
  const userAuthorization = `Bearer ${userLogin.json<{ accessToken: string }>().accessToken}`;
  return { app, store, userAuthorization, adminAuthorization: testApp.adminAuthorization };
}

describe("route protection", () => {
  it("answers 401 on a route that is not built yet when there is no token", async () => {
    const { app } = await start();
    for (const authorization of [undefined, "Bearer nonsense", "Basic abc"]) {
      const response = await app.inject({
        method: "GET",
        url: "/api/v1/albums",
        headers: authorization === undefined ? {} : { authorization },
      });
      expect(response.statusCode).toBe(401);
      expect(response.json<{ code: string }>().code).toBe("unauthorized");
    }
  });

  it("lets a signed-in user reach their routes, and the public routes need no token", async () => {
    const { app, userAuthorization } = await start();
    const albums = await app.inject({
      method: "GET",
      url: "/api/v1/albums",
      headers: { authorization: userAuthorization },
    });
    expect(albums.statusCode).toBe(501);
    for (const url of ["/api/v1/health", "/api/v1/openapi.json"]) {
      expect((await app.inject({ method: "GET", url })).statusCode).toBe(200);
    }
  });

  it("answers 401, 403 and success on an admin route", async () => {
    const { app, userAuthorization, adminAuthorization } = await start();
    const get = (authorization?: string) =>
      app.inject({
        method: "GET",
        url: "/api/v1/admin/users",
        headers: authorization === undefined ? {} : { authorization },
      });

    expect((await get()).statusCode).toBe(401);
    const forbidden = await get(userAuthorization);
    expect(forbidden.statusCode).toBe(403);
    expect(forbidden.json<{ code: string }>().code).toBe("forbidden");
    expect((await get(await adminAuthorization())).statusCode).toBe(501);
  });

  it("stops a disabled user's access token at once", async () => {
    const { app, store, userAuthorization } = await start();
    const user = await store.findUserByUsername("ordinary");
    if (user === undefined) throw new Error("no user");
    if (app.database.dialect !== "sqlite") throw new Error("expected SQLite");
    app.database.db
      .update(users)
      .set({ disabledAt: new Date() })
      .where(eq(users.id, user.id))
      .run();

    const response = await app.inject({
      method: "GET",
      url: "/api/v1/albums",
      headers: { authorization: userAuthorization },
    });
    expect(response.statusCode).toBe(401);
  });
});
