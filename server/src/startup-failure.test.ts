import { DrizzleQueryError } from "drizzle-orm/errors";
import { describe, expect, it } from "vitest";
import { ConfigError } from "./config/config.js";
import { describeFailure } from "./startup-failure.js";

describe("describeFailure", () => {
  it("shows the cause of a failed start, such as an unreachable database", () => {
    const refused = Object.assign(new Error("connect ECONNREFUSED 127.0.0.1:5432"), {
      code: "ECONNREFUSED",
    });
    const text = describeFailure(new Error("migration failed", { cause: refused }), "/data");
    expect(text).toContain("ECONNREFUSED");
  });

  it("leaves out the values of a failed query", () => {
    const failure = new DrizzleQueryError(
      "insert into settings",
      ["secret-marker"],
      new Error("x"),
    );
    expect(describeFailure(failure, "/data")).not.toContain("secret-marker");
  });

  it("explains a configuration error", () => {
    expect(describeFailure(new ConfigError("PORT is wrong"), undefined)).toBe(
      "Configuration error: PORT is wrong",
    );
  });
});
