import { describe, expect, it } from "vitest";
import { shouldAddDevelopmentAdmin } from "./dev-environment.js";

const local = { HOST: "127.0.0.1", PUBLIC_URL: "http://localhost:3000" };

describe("shouldAddDevelopmentAdmin", () => {
  it("adds the admin in the temporary folder of a local server", () => {
    expect(shouldAddDevelopmentAdmin(local, true)).toBe(true);
    expect(shouldAddDevelopmentAdmin({ ...local, DATABASE_URL: "  " }, true)).toBe(true);
  });

  it.each([
    ["your own DATA_DIR", local, false],
    ["a DATABASE_URL", { ...local, DATABASE_URL: "postgres://db.example.com/fotobunker" }, true],
    ["a non-local HOST", { ...local, HOST: "0.0.0.0" }, true],
    ["a non-local PUBLIC_URL", { ...local, PUBLIC_URL: "https://photos.example.com" }, true],
    ["a PUBLIC_URL that is not a URL", { ...local, PUBLIC_URL: "localhost" }, true],
    ["an ADMIN_USERNAME", { ...local, ADMIN_USERNAME: "me" }, true],
    ["an ADMIN_PASSWORD", { ...local, ADMIN_PASSWORD: "my-own-password" }, true],
  ])("refuses %s", (_name, environment, createdTemporaryDirectory) => {
    expect(shouldAddDevelopmentAdmin(environment, createdTemporaryDirectory)).toBe(false);
  });
});
