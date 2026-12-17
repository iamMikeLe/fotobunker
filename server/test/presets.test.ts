import { randomUUID } from "node:crypto";
import { afterEach, describe, expect, it } from "vitest";
import { hashPassword } from "../src/auth/passwords.js";
import { createAuthStore } from "../src/auth/store.js";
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
  await createAuthStore(app.database).insertUser({
    id: randomUUID(),
    username: "ordinary",
    passwordHash: await hashPassword("ordinary-password"),
    role: "user",
    createdAt: new Date(),
  });
  const login = await app.inject({
    method: "POST",
    url: "/api/v1/auth/login",
    payload: { username: "ordinary", password: "ordinary-password" },
  });
  const userAuthorization = `Bearer ${login.json<{ accessToken: string }>().accessToken}`;
  return { app, userAuthorization, adminAuthorization: await testApp.adminAuthorization() };
}

describe("presets", () => {
  it("lists the three presets with Balanced as the default until the admin changes it", async () => {
    const { app, userAuthorization } = await start();
    const response = await app.inject({
      method: "GET",
      url: "/api/v1/presets",
      headers: { authorization: userAuthorization },
    });
    expect(response.statusCode).toBe(200);
    const body = response.json<{ defaultPreset: string; presets: { name: string }[] }>();
    expect(body.defaultPreset).toBe("balanced");
    expect(body.presets.map((preset) => preset.name)).toEqual([
      "space_saver",
      "balanced",
      "high_quality",
    ]);
  });

  it("needs a signed-in user", async () => {
    const { app } = await start();
    const response = await app.inject({ method: "GET", url: "/api/v1/presets" });
    expect(response.statusCode).toBe(401);
  });

  it("does not let a normal user read or change the settings", async () => {
    const { app, userAuthorization } = await start();
    const headers = { authorization: userAuthorization };
    const read = await app.inject({ method: "GET", url: "/api/v1/admin/settings", headers });
    expect(read.statusCode).toBe(403);
    const change = await app.inject({
      method: "PATCH",
      url: "/api/v1/admin/settings",
      headers,
      payload: { defaultPreset: "space_saver" },
    });
    expect(change.statusCode).toBe(403);
    const list = await app.inject({ method: "GET", url: "/api/v1/presets", headers });
    expect(list.json<{ defaultPreset: string }>().defaultPreset).toBe("balanced");
  });

  it("lets the admin change the default, and the presets list shows it at once", async () => {
    const { app, userAuthorization, adminAuthorization } = await start();
    const change = await app.inject({
      method: "PATCH",
      url: "/api/v1/admin/settings",
      headers: { authorization: adminAuthorization },
      payload: { defaultPreset: "high_quality" },
    });
    expect(change.statusCode).toBe(200);
    expect(change.json()).toEqual({ defaultPreset: "high_quality" });

    const read = await app.inject({
      method: "GET",
      url: "/api/v1/admin/settings",
      headers: { authorization: adminAuthorization },
    });
    expect(read.json()).toEqual({ defaultPreset: "high_quality" });
    const list = await app.inject({
      method: "GET",
      url: "/api/v1/presets",
      headers: { authorization: userAuthorization },
    });
    expect(list.json<{ defaultPreset: string }>().defaultPreset).toBe("high_quality");
  });

  it("rejects an unknown preset and keeps the default, and an empty change changes nothing", async () => {
    const { app, adminAuthorization } = await start();
    const headers = { authorization: adminAuthorization };
    const bad = await app.inject({
      method: "PATCH",
      url: "/api/v1/admin/settings",
      headers,
      payload: { defaultPreset: "ultra" },
    });
    expect(bad.statusCode).toBe(400);
    expect(bad.json<{ code: string }>().code).toBe("validation_failed");
    const empty = await app.inject({
      method: "PATCH",
      url: "/api/v1/admin/settings",
      headers,
      payload: {},
    });
    expect(empty.statusCode).toBe(200);
    expect(empty.json()).toEqual({ defaultPreset: "balanced" });
  });
});
