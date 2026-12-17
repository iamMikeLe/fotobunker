import { afterEach, describe, expect, it } from "vitest";
import { createTestApp, type TestApp } from "./helpers/app.js";

let testApp: TestApp | undefined;

afterEach(async () => {
  await testApp?.close();
  testApp = undefined;
});

async function start(): Promise<TestApp> {
  testApp = await createTestApp();
  return testApp;
}

describe("error shape", () => {
  it("falls back to request_failed for a 4xx error without a code", async () => {
    const { app } = await start();
    app.get("/api/v1/teapot", () => {
      throw Object.assign(new Error("short and stout"), { statusCode: 418 });
    });
    const response = await app.inject({ method: "GET", url: "/api/v1/teapot" });
    expect(response.statusCode).toBe(418);
    expect(response.json()).toEqual({ code: "request_failed", message: "short and stout" });
  });

  it("answers 415 unsupported_media_type for a body type the route cannot read", async () => {
    const { app } = await start();
    const response = await app.inject({
      method: "POST",
      url: "/api/v1/auth/login",
      headers: { "content-type": "application/xml" },
      payload: "ada",
    });
    expect(response.statusCode).toBe(415);
    expect(response.json<{ code: string }>().code).toBe("unsupported_media_type");
  });

  it("answers 413 payload_too_large for a body over the limit", async () => {
    const { app } = await start();
    const response = await app.inject({
      method: "POST",
      url: "/api/v1/auth/login",
      headers: { "content-type": "application/json" },
      payload: JSON.stringify({ username: "ada", password: "x".repeat(2 * 1024 * 1024) }),
    });
    expect(response.statusCode).toBe(413);
    expect(response.json<{ code: string }>().code).toBe("payload_too_large");
  });
});
