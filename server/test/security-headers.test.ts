import { afterEach, describe, expect, it, vi } from "vitest";
import { createTestApp, type TestApp } from "./helpers/app.js";
import { describeOnEachDatabase } from "./helpers/databases.js";
import { addUser, seedMedia } from "./helpers/library.js";

describeOnEachDatabase("security: response headers and error bodies", (open) => {
  let testApp: TestApp | undefined;

  afterEach(async () => {
    vi.restoreAllMocks();
    await testApp?.close();
    testApp = undefined;
  });

  async function start() {
    testApp = await open();
    await testApp.app.ready();
    return { app: testApp.app, alice: await addUser(testApp.app, "alice") };
  }

  it("sets the security headers on success, validation, 401, 404 and unknown-method answers", async () => {
    const { app, alice } = await start();
    const authorization = alice.authorization;
    const responses = await Promise.all([
      app.inject({ method: "GET", url: "/api/v1/health" }),
      app.inject({ method: "GET", url: "/api/v1/albums", headers: { authorization } }),
      app.inject({ method: "GET", url: "/api/v1/albums" }),
      app.inject({ method: "GET", url: "/api/v1/no-such-route" }),
      app.inject({ method: "DELETE", url: "/api/v1/health" }),
      app.inject({
        method: "POST",
        url: "/api/v1/auth/login",
        payload: { username: 1 },
      }),
    ]);
    expect(responses.map((response) => response.statusCode)).toEqual([
      200, 200, 401, 404, 404, 400,
    ]);
    for (const response of responses) {
      expect(response.headers["x-content-type-options"]).toBe("nosniff");
      expect(response.headers["referrer-policy"]).toBe("no-referrer");
      expect(response.headers["x-frame-options"]).toBe("DENY");
      expect(response.headers["content-security-policy"]).toBe(
        "default-src 'none'; frame-ancestors 'none'",
      );
    }
  });

  it("sets the headers on tus answers", async () => {
    const { app, alice } = await start();
    const created = await app.inject({
      method: "POST",
      url: "/api/v1/uploads",
      headers: {
        authorization: alice.authorization,
        "tus-resumable": "1.0.0",
        "upload-length": "10",
        "upload-metadata": [
          ["sha256", "0".repeat(64)],
          ["taken_at", "2024-06-15T10:30:00+02:00"],
          ["kind", "photo"],
          ["mime", "image/jpeg"],
          ["width", "10"],
          ["height", "10"],
          ["original_bytes", "20"],
        ]
          .map(([key, value]) => `${key ?? ""} ${Buffer.from(value ?? "").toString("base64")}`)
          .join(","),
      },
    });
    expect(created.statusCode).toBe(201);
    const head = await app.inject({
      method: "HEAD",
      url: new URL(String(created.headers["location"])).pathname,
      headers: { authorization: alice.authorization, "tus-resumable": "1.0.0" },
    });
    for (const response of [created, head]) {
      expect(response.headers["x-content-type-options"]).toBe("nosniff");
      expect(response.headers["referrer-policy"]).toBe("no-referrer");
      expect(response.headers["x-frame-options"]).toBe("DENY");
      expect(response.headers["content-security-policy"]).toContain("frame-ancestors 'none'");
    }
  });

  it("keeps the file CSP (sandbox) on media files and adds the other headers", async () => {
    const { app, alice } = await start();
    const { id } = await seedMedia(app, alice);
    const response = await app.inject({
      method: "GET",
      url: `/api/v1/media/${id}/file`,
      headers: { authorization: alice.authorization },
    });
    expect(response.headers["content-security-policy"]).toContain("sandbox");
    expect(response.headers["x-content-type-options"]).toBe("nosniff");
    expect(response.headers["referrer-policy"]).toBe("no-referrer");
    expect(response.headers["x-frame-options"]).toBe("DENY");
  });

  it("answers an unexpected failure with a generic body and the headers, never a stack or message", async () => {
    const { app, alice } = await start();
    vi.spyOn(app.auth, "authenticate").mockRejectedValue(
      new Error("SELECT password_hash FROM users failed at /srv/app/secret.ts:12"),
    );
    const response = await app.inject({
      method: "GET",
      url: "/api/v1/albums",
      headers: { authorization: alice.authorization },
    });
    expect(response.statusCode).toBe(500);
    expect(response.json()).toEqual({
      code: "internal_error",
      message: "Something went wrong on the server",
    });
    for (const leak of ["SELECT", "password_hash", "secret.ts", "/srv", " at ", "stack"]) {
      expect(response.body).not.toContain(leak);
    }
    expect(response.headers["x-content-type-options"]).toBe("nosniff");
  });
});

// HSTS depends only on the configured address, so this runs on SQLite alone.
describe("security: transport header", () => {
  let testApp: TestApp | undefined;

  afterEach(async () => {
    await testApp?.close();
    testApp = undefined;
  });

  async function hsts(publicUrl: string) {
    testApp = await createTestApp({ environment: { PUBLIC_URL: publicUrl } });
    await testApp.app.ready();
    const response = await testApp.app.inject({ method: "GET", url: "/api/v1/health" });
    return response.headers["strict-transport-security"];
  }

  it("sends HSTS only when PUBLIC_URL is https", async () => {
    expect(await hsts("https://photos.example.com")).toBe("max-age=31536000");
  });

  it("does not send HSTS over plain http", async () => {
    expect(await hsts("http://localhost:3000")).toBeUndefined();
  });
});
