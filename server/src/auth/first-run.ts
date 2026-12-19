import { randomUUID } from "node:crypto";
import { ConfigError, type Config } from "../config/config.js";
import { maximumPasswordLength, minimumPasswordLength } from "./password-limits.js";
import { hashPassword } from "./passwords.js";
import type { AuthStore } from "./store.js";

// The value in `.env.example`; anyone who copies the file without editing it must be stopped.
const examplePassword = "change-me";

/**
 * With no users yet, creates the admin from `ADMIN_USERNAME` / `ADMIN_PASSWORD`; without those the
 * server refuses to start. Once a user exists the variables are ignored.
 */
export async function createFirstAdmin(
  store: AuthStore,
  admin: Config["admin"],
  now: Date,
): Promise<void> {
  if ((await store.countUsers()) > 0) return;
  if (admin === undefined) {
    throw new ConfigError(
      "There are no users yet. Set ADMIN_USERNAME and ADMIN_PASSWORD to create the first admin, then start the server again.",
    );
  }
  if (admin.password === examplePassword) {
    throw new ConfigError("ADMIN_PASSWORD is still the example value; choose your own password");
  }
  // Counted in characters, as the request schemas count them.
  const length = Array.from(admin.password).length;
  if (length > maximumPasswordLength) {
    throw new ConfigError(
      `ADMIN_PASSWORD must be at most ${String(maximumPasswordLength)} characters, or sign-in would refuse it`,
    );
  }
  if (length < minimumPasswordLength) {
    throw new ConfigError(
      `ADMIN_PASSWORD must be at least ${String(minimumPasswordLength)} characters`,
    );
  }
  await store.insertUser({
    id: randomUUID(),
    username: admin.username,
    passwordHash: await hashPassword(admin.password),
    role: "admin",
    createdAt: now,
  });
}
