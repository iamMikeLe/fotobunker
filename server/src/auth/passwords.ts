import { hash, verify } from "@node-rs/argon2";
import { randomBytes } from "node:crypto";

/** Hashes a password with Argon2id (the library's default algorithm). */
export function hashPassword(password: string): Promise<string> {
  return hash(password);
}

let decoyHash: Promise<string> | undefined;

/** Computes the hash used for unknown usernames; call it at startup so a failure stops the server. */
export function prepareDecoyHash(): Promise<string> {
  return (decoyHash ??= hash(randomBytes(16).toString("hex")));
}

/**
 * Checks a password against a stored hash. With no hash (an unknown user) it still does the same
 * amount of work, so the response time does not reveal whether the username exists.
 */
export async function verifyPassword(
  storedHash: string | undefined,
  password: string,
): Promise<boolean> {
  try {
    const matches = await verify(storedHash ?? (await prepareDecoyHash()), password);
    return storedHash !== undefined && matches;
  } catch {
    return false; // a malformed stored hash never signs anyone in
  }
}
