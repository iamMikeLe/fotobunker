import { describe, expect, it } from "vitest";
import { createTestApp } from "./helpers/app.js";

describe("GET /api/v1/health", () => {
  it("returns 200 and the status body", async () => {
    const { app, close } = await createTestApp();
    const response = await app.inject({ method: "GET", url: "/api/v1/health" });
    expect(response.statusCode).toBe(200);
    expect(response.json()).toEqual({ status: "ok" });
    await close();
  });

  it("returns 404 for an unknown route", async () => {
    const { app, close } = await createTestApp();
    const response = await app.inject({ method: "GET", url: "/api/v1/nope" });
    expect(response.statusCode).toBe(404);
    await close();
  });
});
