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
    const { app, adminAuthorization } = await start();
    const authorization = await adminAuthorization();
    const response = await app.inject({
      method: "GET",
      url: "/api/v1/albums",
      headers: { authorization },
    });
    expect(response.statusCode).toBe(501);
    expect(response.json()).toEqual({
      code: "not_implemented",
      message: expect.any(String) as unknown,
    });
  });
});

describe("tus chunk upload", () => {
  it("accepts the chunk content type and answers 404 for an unknown upload", async () => {
    const { app, adminAuthorization } = await start();
    const authorization = await adminAuthorization();
    const response = await app.inject({
      method: "PATCH",
      url: "/api/v1/uploads/3f2b7c1e-8d4a-4b6e-9c1d-2a5e7f0b9d11",
      headers: {
        authorization,
        "content-type": "application/offset+octet-stream",
        "tus-resumable": "1.0.0",
        "upload-offset": "0",
      },
      payload: "chunk",
    });
    expect(response.statusCode).toBe(404);
  });
});

describe("admin settings request body", () => {
  it("accepts a known preset", async () => {
    const { app, adminAuthorization } = await start();
    const authorization = await adminAuthorization();
    const response = await app.inject({
      method: "PATCH",
      url: "/api/v1/admin/settings",
      headers: { authorization },
      payload: { defaultPreset: "balanced" },
    });
    expect(response.statusCode).toBe(200);
  });

  it("rejects an unknown preset with validation_failed", async () => {
    const { app, adminAuthorization } = await start();
    const response = await app.inject({
      method: "PATCH",
      url: "/api/v1/admin/settings",
      headers: { authorization: await adminAuthorization() },
      payload: { defaultPreset: "nope" },
    });
    expect(response.statusCode).toBe(400);
    expect(response.json<{ code: string }>().code).toBe("validation_failed");
  });
});

interface Operation {
  operationId?: string;
  requestBody?: { content: Record<string, { schema: { title?: string; $ref?: string } }> };
}
interface Document {
  paths: Record<string, Record<string, Operation>>;
  components: { schemas: Record<string, Record<string, unknown>> };
}

async function loadDocument(): Promise<Document> {
  const { app } = await start();
  const response = await app.inject({ method: "GET", url: "/api/v1/openapi.json" });
  return response.json<Document>();
}

describe("operation ids", () => {
  it("gives every operation a unique id and names the ones the client calls first", async () => {
    const document = await loadDocument();
    const ids = Object.values(document.paths).flatMap((methods) =>
      Object.values(methods).map((operation) => operation.operationId),
    );
    expect(ids.length).toBeGreaterThan(20);
    expect(ids.every((id) => typeof id === "string" && /^[a-z][A-Za-z0-9]*$/.test(id))).toBe(true);
    expect(new Set(ids).size).toBe(ids.length);
    expect(ids).toEqual(
      expect.arrayContaining([
        "login",
        "refreshSession",
        "logout",
        "listMedia",
        "getMediaThumbnail",
        "listAlbums",
        "addMediaToAlbum",
        "getMyStorage",
        "getAdminSettings",
        "updateAdminSettings",
      ]),
    );
  });

  it("documents the tus offset route as a HEAD with its own id, and no other HEAD", async () => {
    const document = await loadDocument();
    const methods = Object.entries(document.paths).flatMap(([path, item]) =>
      Object.keys(item).map((method) => `${method} ${path}`),
    );
    expect(methods.filter((entry) => entry.startsWith("head "))).toEqual([
      "head /api/v1/uploads/{id}",
    ]);
    expect(document.paths["/api/v1/uploads/{id}"]?.["head"]?.operationId).toBe("getUploadOffset");
    expect(document.paths["/api/v1/media/check"]?.["get"]?.operationId).toBe("checkMedia");
  });

  it("keeps the spec endpoint out of the document", async () => {
    const document = await loadDocument();
    expect(Object.keys(document.paths)).not.toContain("/api/v1/openapi.json");
  });
});

describe("named schemas", () => {
  it("lists the shared response bodies and the role once", async () => {
    const document = await loadDocument();
    expect(Object.keys(document.components.schemas)).toEqual(
      expect.arrayContaining([
        "Role",
        "AlbumList",
        "PresetList",
        "StorageUsage",
        "AdminStorageUsage",
        "AdminSettings",
        "UserList",
      ]),
    );
    expect(JSON.stringify(document.components.schemas["User"])).toContain(
      "#/components/schemas/Role",
    );
  });

  it("shares Role, Gps and MediaCheck between requests and responses", async () => {
    const document = await loadDocument();
    const createUser = JSON.stringify(
      document.paths["/api/v1/admin/users"]?.["post"]?.requestBody?.content["application/json"],
    );
    expect(createUser).toContain('"role":{"$ref":"#/components/schemas/Role"}');
    expect(JSON.stringify(document.components.schemas["MediaItem"])).toContain(
      "#/components/schemas/Gps",
    );
    expect(Object.keys(document.components.schemas)).toContain("MediaCheck");
    const settings = JSON.stringify(
      document.paths["/api/v1/admin/settings"]?.["patch"]?.requestBody?.content["application/json"],
    );
    expect(settings).toContain('"defaultPreset":{"$ref":"#/components/schemas/PresetName"}');
  });

  it("titles each request body so the client types are named after it", async () => {
    const document = await loadDocument();
    const title = (path: string, method: string): string | undefined =>
      document.paths[path]?.[method]?.requestBody?.content["application/json"]?.schema.title;
    expect(title("/api/v1/auth/login", "post")).toBe("LoginRequest");
    expect(title("/api/v1/auth/refresh", "post")).toBe("RefreshRequest");
    expect(title("/api/v1/auth/logout", "post")).toBe("LogoutRequest");
    expect(title("/api/v1/albums/{id}/media", "post")).toBe("AddMediaToAlbumRequest");
  });
});

describe("byte counts", () => {
  it("are 64-bit integers", async () => {
    const document = await loadDocument();
    const properties = (name: string): unknown => document.components.schemas[name]?.["properties"];
    const int64 = { type: "integer", format: "int64", minimum: 0 };
    expect(properties("MediaItem")).toMatchObject({ bytes: int64, originalBytes: int64 });
    expect(properties("StorageUsage")).toMatchObject({ usedBytes: int64, savedBytes: int64 });
    expect(properties("AdminStorageUsage")).toMatchObject({
      totalUsedBytes: int64,
      freeBytes: int64,
    });
    expect(JSON.stringify(document.components.schemas["User"])).toContain('"format":"int64"');
  });

  it("still accept a byte count above 32 bits in a request", async () => {
    const { app, adminAuthorization } = await start();
    const authorization = await adminAuthorization();
    const response = await app.inject({
      method: "POST",
      url: "/api/v1/admin/users",
      headers: { authorization },
      payload: { username: "ana", password: "long-enough-password", quotaBytes: 5_000_000_000 },
    });
    expect(response.statusCode).toBe(201);
  });
});

describe("duplicate check", () => {
  const sha256 = "a".repeat(64);

  it("answers a valid checksum with no media id when the file is unknown", async () => {
    const { app, adminAuthorization } = await start();
    const authorization = await adminAuthorization();
    const response = await app.inject({
      method: "GET",
      url: `/api/v1/media/check?sha256=${sha256}`,
      headers: { authorization },
    });
    expect(response.statusCode).toBe(200);
    expect(response.json()).toEqual({ mediaId: null });
  });

  it("answers 400 for a checksum that is not 64 lowercase hex characters", async () => {
    const { app, adminAuthorization } = await start();
    const authorization = await adminAuthorization();
    const response = await app.inject({
      method: "GET",
      url: "/api/v1/media/check?sha256=XYZ",
      headers: { authorization },
    });
    expect(response.statusCode).toBe(400);
    expect(response.json<{ code: string }>().code).toBe("validation_failed");
  });
});
