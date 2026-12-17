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

describe("GET /api/v1/openapi.json", () => {
  it("serves an OpenAPI 3.1 document that contains the login route", async () => {
    const { app } = await start();
    const response = await app.inject({ method: "GET", url: "/api/v1/openapi.json" });
    expect(response.statusCode).toBe(200);
    const document = response.json<{ openapi: string; paths: Record<string, unknown> }>();
    expect(document.openapi).toMatch(/^3\.1\./);
    expect(Object.keys(document.paths)).toContain("/api/v1/auth/login");
  });

  it("describes the tus routes with their headers", async () => {
    const { app } = await start();
    const response = await app.inject({ method: "GET", url: "/api/v1/openapi.json" });
    const text = response.body.toLowerCase();
    expect(text).toContain("/api/v1/uploads/{id}");
    expect(text).toContain("upload-offset");
    expect(text).toContain("tus-resumable");
  });
});

describe("request validation", () => {
  it("answers 400 with the error shape when the body breaks the schema", async () => {
    const { app } = await start();
    const response = await app.inject({
      method: "POST",
      url: "/api/v1/auth/login",
      payload: { username: "ada" },
    });
    expect(response.statusCode).toBe(400);
    expect(response.json()).toEqual({
      code: "validation_failed",
      message: expect.stringContaining("password") as unknown,
    });
  });
});

describe("routes that are not built yet", () => {
  it("answer 501 with the error shape", async () => {
    const { app } = await start();
    const response = await app.inject({ method: "GET", url: "/api/v1/albums" });
    expect(response.statusCode).toBe(501);
    expect(response.json()).toEqual({
      code: "not_implemented",
      message: expect.any(String) as unknown,
    });
  });

  it("answer 501 for a tus chunk upload", async () => {
    const { app } = await start();
    const response = await app.inject({
      method: "PATCH",
      url: "/api/v1/uploads/3f2b7c1e-8d4a-4b6e-9c1d-2a5e7f0b9d11",
      headers: {
        "content-type": "application/offset+octet-stream",
        "tus-resumable": "1.0.0",
        "upload-offset": "0",
      },
      payload: "chunk",
    });
    expect(response.statusCode).toBe(501);
  });
});
