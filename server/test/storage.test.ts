import { createReadStream } from "node:fs";
import { mkdir, mkdtemp, readdir, readFile, rm, stat, symlink, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { Readable } from "node:stream";
import { buffer } from "node:stream/consumers";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { createLocalDiskStorage } from "../src/storage/local-disk.js";
import { StorageConflictError, StorageRangeError, type Storage } from "../src/storage/storage.js";

const key = "library/alice/2025/06/20250607_080910_01JABC.jpg";
let folder: string;
let storage: Storage;

beforeEach(async () => {
  folder = await mkdtemp(join(tmpdir(), "fotobunker-storage-"));
  await mkdir(join(folder, "library"));
  await mkdir(join(folder, "cache"));
  storage = createLocalDiskStorage(folder);
});

afterEach(async () => {
  await rm(folder, { recursive: true, force: true });
});

describe("local disk storage", () => {
  it("writes a stream, reads a byte range, stats and deletes", async () => {
    const written = await storage.write(key, Readable.from([Buffer.from("0123456789")]));
    expect(written).toEqual({ bytes: 10 });
    expect(await readFile(join(folder, key), "utf8")).toBe("0123456789");

    expect(await storage.stat(key)).toEqual({ bytes: 10 });
    expect((await buffer(await storage.read(key))).toString()).toBe("0123456789");
    expect((await buffer(await storage.read(key, { start: 2, end: 5 }))).toString()).toBe("2345");
    expect((await buffer(await storage.read(key, { start: 8 }))).toString()).toBe("89");

    await storage.delete(key);
    expect(await storage.stat(key)).toBeUndefined();
    await storage.delete(key); // deleting a missing file is not an error
  });

  it("leaves no file behind when the stream fails half way", async () => {
    const failing = new Readable({ read() {} });
    failing.push(Buffer.from("partial"));
    setTimeout(() => failing.destroy(new Error("connection lost")), 10);
    await expect(storage.write(key, failing)).rejects.toThrow("connection lost");
    expect(await storage.stat(key)).toBeUndefined();
    expect(await readdir(join(folder, "library", "alice", "2025", "06"))).toEqual([]);
  });

  it("rejects without crashing when the stream fails before the write starts", async () => {
    const failing = new Readable({ read() {} });
    failing.destroy(new Error("early failure"));
    await expect(storage.write(key, failing)).rejects.toThrow("early failure");
    await expect(storage.stat(key)).resolves.toBeUndefined();
    const leftovers = await readdir(join(folder, "library"), { recursive: true });
    expect(leftovers.filter((name) => name.endsWith(".tmp"))).toEqual([]);
  });

  it("rejects without crashing for a file stream that cannot be opened", async () => {
    const missing = createReadStream(join(folder, "does-not-exist"));
    await expect(storage.write(key, missing)).rejects.toThrow("ENOENT");
    await expect(storage.stat(key)).resolves.toBeUndefined();
  });

  it("replaces an existing cache file", async () => {
    const cacheKey = "cache/thumbnails/01JABC.webp";
    await storage.write(cacheKey, Readable.from([Buffer.from("first")]));
    await storage.write(cacheKey, Readable.from([Buffer.from("second")]));
    expect(await readFile(join(folder, cacheKey), "utf8")).toBe("second");
  });

  it("refuses to overwrite a library file and keeps the original", async () => {
    await storage.write(key, Readable.from([Buffer.from("first")]));
    await expect(storage.write(key, Readable.from([Buffer.from("second")]))).rejects.toThrow(
      StorageConflictError,
    );
    expect(await readFile(join(folder, key), "utf8")).toBe("first");
    expect(await readdir(join(folder, "library", "alice", "2025", "06"))).toHaveLength(1);
  });

  it.each([
    { start: -1 },
    { start: 5, end: 4 },
    { start: 1.5 },
    { start: 0, end: Number.NaN },
    { start: Number.POSITIVE_INFINITY },
  ])("rejects the invalid range %j", async (range) => {
    await storage.write(key, Readable.from([Buffer.from("0123456789")]));
    await expect(storage.read(key, range)).rejects.toThrow(StorageRangeError);
  });

  it.each([
    "library/../fotobunker.db",
    "../outside",
    "/etc/passwd",
    "other/file.jpg",
    "library",
    "cache/../library/x",
  ])("refuses the path %j", async (path) => {
    await expect(storage.write(path, Readable.from([Buffer.from("x")]))).rejects.toThrow();
    await expect(storage.read(path)).rejects.toThrow();
    await expect(storage.delete(path)).rejects.toThrow();
  });

  it("does not follow a symlink out of the data folder", async () => {
    const outside = await mkdtemp(join(tmpdir(), "fotobunker-outside-"));
    try {
      await writeFile(join(outside, "secret.txt"), "secret");
      await symlink(outside, join(folder, "library", "evil"));
      await expect(storage.read("library/evil/secret.txt")).rejects.toThrow();
      await expect(
        storage.write("library/evil/new.txt", Readable.from([Buffer.from("x")])),
      ).rejects.toThrow();
      await expect(stat(join(outside, "new.txt"))).rejects.toThrow();
    } finally {
      await rm(outside, { recursive: true, force: true });
    }
  });

  it("gives the local path of an existing file, and refuses traversal and missing files", async () => {
    await storage.write(key, Readable.from([Buffer.from("x")]));
    expect(await storage.localPath?.(key)).toBe(join(folder, key));
    await expect(storage.localPath?.("library/../../etc/passwd")).rejects.toThrow();
    await expect(storage.localPath?.("library/alice/missing.jpg")).rejects.toThrow();
    await expect(storage.localPath?.("library/alice")).rejects.toThrow();
  });
});
