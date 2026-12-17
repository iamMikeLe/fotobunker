import { describe, expect, it } from "vitest";
import { ConfigError, loadConfig } from "./config.js";

const valid = { PUBLIC_URL: "https://photos.example.com" };

describe("loadConfig", () => {
  it("fills in the defaults", () => {
    expect(loadConfig(valid)).toEqual({
      publicUrl: "https://photos.example.com",
      dataDirectory: "/data",
      databaseUrl: "/data/fotobunker.db",
      admin: undefined,
      host: "0.0.0.0",
      port: 3000,
      uploadLimitBytes: 4 * 1024 ** 3,
    });
  });

  it("puts the default database inside DATA_DIR and reads every setting", () => {
    const config = loadConfig({
      PUBLIC_URL: "http://localhost:8080/",
      DATA_DIR: "/srv/photos",
      ADMIN_USERNAME: "admin",
      ADMIN_PASSWORD: "change-me",
      PORT: "8080",
      UPLOAD_LIMIT_BYTES: "1000",
    });
    expect(config).toMatchObject({
      publicUrl: "http://localhost:8080",
      databaseUrl: "/srv/photos/fotobunker.db",
      admin: { username: "admin", password: "change-me" },
      port: 8080,
      uploadLimitBytes: 1000,
    });
  });

  it("accepts a Postgres DATABASE_URL", () => {
    const databaseUrl = "postgres://user:pass@localhost:5432/fotobunker";
    expect(loadConfig({ ...valid, DATABASE_URL: databaseUrl }).databaseUrl).toBe(databaseUrl);
  });

  it("fails with a message naming PUBLIC_URL when it is missing or blank", () => {
    expect(() => loadConfig({})).toThrow(ConfigError);
    expect(() => loadConfig({})).toThrow(/PUBLIC_URL/);
    expect(() => loadConfig({ PUBLIC_URL: "  " })).toThrow(/PUBLIC_URL/);
  });

  it.each([
    [{ PUBLIC_URL: "photos.example.com" }, /PUBLIC_URL/],
    [{ PUBLIC_URL: "https://user:pass@photos.example.com" }, /PUBLIC_URL/],
    [{ PUBLIC_URL: "https://photos.example.com/?a=1" }, /PUBLIC_URL/],
    [{ PUBLIC_URL: "https://photos.example.com/#top" }, /PUBLIC_URL/],
    [{ ...valid, PORT: "abc" }, /PORT/],
    [{ ...valid, PORT: "70000" }, /PORT/],
    [{ ...valid, UPLOAD_LIMIT_BYTES: "-1" }, /UPLOAD_LIMIT_BYTES/],
    [{ ...valid, ADMIN_USERNAME: "admin" }, /ADMIN_PASSWORD/],
    [{ ...valid, ADMIN_PASSWORD: "secret" }, /ADMIN_USERNAME/],
  ])("rejects a bad value and names the variable", (environment, message) => {
    expect(() => loadConfig(environment)).toThrow(message);
  });
});
