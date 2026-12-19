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
      trustProxy: false,
      host: "0.0.0.0",
      port: 3000,
      uploadLimitBytes: 4 * 1024 ** 3,
      logLevel: "info",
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

describe("TRUST_PROXY", () => {
  it("is off unless set, and a list of addresses otherwise", () => {
    expect(loadConfig(valid).trustProxy).toBe(false);
    expect(loadConfig({ ...valid, TRUST_PROXY: "loopback, 10.0.0.0/8, ::1" }).trustProxy).toEqual([
      "loopback",
      "10.0.0.0/8",
      "::1",
    ]);
  });

  it.each(["true", "1", "0", "3", "10.0.0.0/40", "nonsense,loopback", "1.2.3.4/5/6"])(
    "rejects %s",
    (value) => {
      expect(() => loadConfig({ ...valid, TRUST_PROXY: value })).toThrow(/TRUST_PROXY/);
    },
  );
});

describe("the admin account", () => {
  it("lowercases the username and keeps the password exactly as written", () => {
    const config = loadConfig({
      ...valid,
      ADMIN_USERNAME: " Admin ",
      ADMIN_PASSWORD: " a secret ",
    });
    expect(config.admin).toEqual({ username: "admin", password: " a secret " });
  });

  it("rejects a username the users module would not accept", () => {
    expect(() => loadConfig({ ...valid, ADMIN_USERNAME: "bad name", ADMIN_PASSWORD: "x" })).toThrow(
      /ADMIN_USERNAME/,
    );
  });

  it("reads LOG_LEVEL and refuses an unknown level", () => {
    expect(loadConfig({ ...valid, LOG_LEVEL: "debug" }).logLevel).toBe("debug");
    expect(() => loadConfig({ ...valid, LOG_LEVEL: "loud" })).toThrow(/LOG_LEVEL/);
  });

  it("does not repeat a bad PUBLIC_URL, which may hold a password", () => {
    const thrown = (value: string) => {
      try {
        loadConfig({ PUBLIC_URL: value });
      } catch (error) {
        return String(error);
      }
      return "";
    };
    expect(thrown("https://user:secret-marker@photos.example.com")).not.toContain("secret-marker");
    expect(thrown("secret-marker")).not.toContain("secret-marker");
  });
});
