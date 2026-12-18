import { describe, expect, it } from "vitest";
import { HttpError } from "../api/errors.js";
import { decodeCursor, encodeCursor } from "./cursor.js";

const id = "0b7a2c1e-6d52-4b57-9a77-0f3f5b1c9d10";

describe("cursor", () => {
  it("round-trips a time and an id, including a time before 1970", () => {
    for (const time of [new Date("2026-03-04T05:06:07.089Z"), new Date("1969-07-20T20:17:40Z")]) {
      expect(decodeCursor(encodeCursor({ time, id }))).toEqual({ time, id });
    }
  });

  it.each(["", "not a cursor", "MTIzfGFiYw", Buffer.from("12_not-an-id").toString("base64url")])(
    "refuses %j with a 400",
    (text) => {
      expect(() => decodeCursor(text)).toThrow(HttpError);
      try {
        decodeCursor(text);
      } catch (error) {
        expect((error as HttpError).statusCode).toBe(400);
      }
    },
  );
});
