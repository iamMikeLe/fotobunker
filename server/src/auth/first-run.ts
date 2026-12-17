import { randomUUID } from "node:crypto";
import { ConfigError, type Config } from "../config/config.js";
import { hashPassword } from "./passwords.js";
import type { AuthStore } from "./store.js";

const minimumPasswordLength = 8;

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
  if (admin.password.length < minimumPasswordLength) {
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
