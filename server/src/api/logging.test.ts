import { DrizzleQueryError } from "drizzle-orm/errors";
import { describe, expect, it } from "vitest";
import { serializeError } from "./logging.js";

describe("serializeError", () => {
  it("drops the query and its parameters from a failed query", () => {
    const databaseError = Object.assign(new Error("duplicate key value"), {
      code: "23505",
      detail: "Key (username)=(detail-marker) already exists.",
    });
    const failure = new DrizzleQueryError("insert into users", ["param-marker"], databaseError);
    const logged = JSON.stringify(serializeError(failure));
    expect(logged).toContain("duplicate key value");
    expect(logged).toContain("23505");
    expect(logged).not.toContain("marker");
    expect(logged).not.toContain("insert into users");
  });

  it("keeps the message and stack of an ordinary error", () => {
    expect(serializeError(new TypeError("bad input"))).toMatchObject({
      type: "TypeError",
      message: "bad input",
    });
  });
});
