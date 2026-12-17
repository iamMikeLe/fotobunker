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

describe("named components", () => {
  it("lists MediaItem once and the timeline route points at it", async () => {
    const { app } = await start();
    const response = await app.inject({ method: "GET", url: "/api/v1/openapi.json" });
    const document = response.json<{
      components: { schemas: Record<string, unknown> };
      paths: Record<string, unknown>;
    }>();
    expect(Object.keys(document.components.schemas)).toEqual(
      expect.arrayContaining([
        "ErrorResponse",
        "MediaItem",
        "MediaPage",
        "Album",
        "User",
        "Preset",
        "TokenPair",
      ]),
    );
    const timeline = JSON.stringify(document.paths["/api/v1/media"]);
    expect(timeline).toContain("#/components/schemas/MediaPage");
    expect(JSON.stringify(document.components.schemas["MediaPage"])).toContain(
      "#/components/schemas/MediaItem",
    );
  });

  it("describes bitrates for 30 and 60 fps and an HDR photo quality in Preset", async () => {
    const { app } = await start();
    const response = await app.inject({ method: "GET", url: "/api/v1/openapi.json" });
    const preset = JSON.stringify(
      response.json<{ components: { schemas: Record<string, unknown> } }>().components.schemas[
        "Preset"
      ],
    );
    for (const key of [
      "videoBitrate30fps",
      "videoBitrate60fps",
      "hdrPhotoJpegQuality",
      "photoWebpQuality",
    ]) {
      expect(preset).toContain(key);
    }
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

describe("admin settings request body", () => {
  it("accepts a known preset and reaches the 501 stub", async () => {
    const { app } = await start();
    const response = await app.inject({
      method: "PATCH",
      url: "/api/v1/admin/settings",
      payload: { defaultPreset: "balanced" },
    });
    expect(response.statusCode).toBe(501);
  });

  it("rejects an unknown preset with validation_failed", async () => {
    const { app } = await start();
    const response = await app.inject({
      method: "PATCH",
      url: "/api/v1/admin/settings",
      payload: { defaultPreset: "nope" },
    });
    expect(response.statusCode).toBe(400);
    expect(response.json<{ code: string }>().code).toBe("validation_failed");
  });
});
