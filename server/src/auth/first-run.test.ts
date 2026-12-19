import { describe, expect, it } from "vitest";
import { createFirstAdmin } from "./first-run.js";
import { maximumPasswordLength } from "./password-limits.js";
import type { AuthStore } from "./store.js";

function storeWith(users: number) {
  const inserted: string[] = [];
  const store = {
    countUsers: () => Promise.resolve(users),
    insertUser: (user: { username: string }) => {
      inserted.push(user.username);
      return Promise.resolve();
    },
  } as unknown as AuthStore; // a partial mock: first-run uses only these two
  return { store, inserted };
}

const now = new Date("2026-01-01T00:00:00Z");

async function failureOf(store: AuthStore, password: string): Promise<string> {
  return createFirstAdmin(store, { username: "admin", password }, now).then(
    () => "",
    (error: unknown) => (error instanceof Error ? error.message : "not an error"),
  );
}

describe("createFirstAdmin", () => {
  it("accepts the longest password sign-in accepts", async () => {
    const { store, inserted } = storeWith(0);
    const password = "p".repeat(maximumPasswordLength);
    await createFirstAdmin(store, { username: "admin", password }, now);
    expect(inserted).toEqual(["admin"]);
  });

  it("refuses a password that is too long, without printing it", async () => {
    const { store, inserted } = storeWith(0);
    const message = await failureOf(store, "p".repeat(maximumPasswordLength + 1));
    expect(message).toMatch(/ADMIN_PASSWORD must be at most 1024 characters/);
    expect(message).not.toContain("ppp");
    expect(inserted).toEqual([]);
  });

  it("refuses a password that is too short", async () => {
    expect(await failureOf(storeWith(0).store, "short")).toMatch(/at least 12/);
  });

  it("ignores an odd ADMIN_PASSWORD once there are users", async () => {
    const { store, inserted } = storeWith(1);
    for (const password of ["p".repeat(maximumPasswordLength + 1), "short", "change-me"]) {
      expect(await failureOf(store, password)).toBe("");
    }
    expect(inserted).toEqual([]);
  });

  it("counts characters, not UTF-16 units: emoji passwords", async () => {
    const accepted = storeWith(0);
    const longest = "\u{1F600}".repeat(maximumPasswordLength);
    expect(await failureOf(accepted.store, longest)).toBe("");
    expect(
      await failureOf(storeWith(0).store, "\u{1F600}".repeat(maximumPasswordLength + 1)),
    ).toMatch(/at most 1024/);
    expect(await failureOf(storeWith(0).store, "\u{1F600}".repeat(11))).toMatch(/at least 12/);
    expect(await failureOf(storeWith(0).store, "\u{1F600}".repeat(12))).toBe("");
  });
});
