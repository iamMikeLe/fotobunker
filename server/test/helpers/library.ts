import { randomUUID } from "node:crypto";
import { Readable } from "node:stream";
import type { FastifyInstance } from "fastify";
import { hashPassword } from "../../src/auth/passwords.js";
import { createAuthStore } from "../../src/auth/store.js";
import { createMediaStore } from "../../src/media/store.js";
import { buildMediaPath } from "../../src/storage/paths.js";

export interface TestUser {
  id: string;
  username: string;
  authorization: string;
}

/** Adds an ordinary user and signs them in. */
export async function addUser(app: FastifyInstance, username: string): Promise<TestUser> {
  const id = randomUUID();
  await createAuthStore(app.database).insertUser({
    id,
    username,
    passwordHash: await hashPassword("test-password-1"),
    role: "user",
    createdAt: new Date(),
  });
  const login = await app.inject({
    method: "POST",
    url: "/api/v1/auth/login",
    payload: { username, password: "test-password-1" },
  });
  return {
    id,
    username,
    authorization: `Bearer ${login.json<{ accessToken: string }>().accessToken}`,
  };
}

export interface SeedOptions {
  id?: string;
  takenAt?: Date;
  content?: Buffer;
  mime?: string;
  kind?: "photo" | "video";
  originalBytes?: number;
  /** Also write a thumbnail and a preview into the cache. */
  withCache?: boolean;
}

/** Writes a library file and its row, as a finished upload would, and returns the row's id and key. */
export async function seedMedia(app: FastifyInstance, user: TestUser, options: SeedOptions = {}) {
  const id = options.id ?? randomUUID();
  const content = options.content ?? Buffer.from("abcdefghij");
  const takenAt = options.takenAt ?? new Date("2026-01-01T00:00:00Z");
  const path = buildMediaPath({ username: user.username, mediaId: id, extension: "bin", takenAt });
  await app.storage.write(path, Readable.from([content]));
  const result = await createMediaStore(app.database).insertWithinQuota({
    id,
    userId: user.id,
    kind: options.kind ?? "video",
    path,
    sha256: id.replaceAll("-", "").padEnd(64, "0"),
    bytes: content.length,
    originalBytes: options.originalBytes ?? content.length,
    width: 10,
    height: 10,
    takenAt,
    mime: options.mime ?? "video/mp4",
    createdAt: new Date(),
  });
  if (result.status !== "created") throw new Error(`seed failed: ${result.status}`);
  if (options.withCache) {
    await app.storage.write(`cache/${id}/thumb.webp`, Readable.from([Buffer.from("thumb")]));
    await app.storage.write(`cache/${id}/preview.webp`, Readable.from([Buffer.from("preview")]));
  }
  return { id, path, sha256: id.replaceAll("-", "").padEnd(64, "0") };
}
