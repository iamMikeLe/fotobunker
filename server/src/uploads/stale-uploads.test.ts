import { mkdir, mkdtemp, readdir, rm, symlink, utimes, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { FileStore } from "@tus/file-store";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { claimUpload } from "./complete.js";
import { removeStaleUploads } from "./stale-uploads.js";

const hour = 60 * 60 * 1000;
const now = new Date("2026-03-10T12:00:00Z");
let directory: string;

beforeEach(async () => {
  directory = await mkdtemp(join(tmpdir(), "fotobunker-stale-uploads-"));
});

afterEach(async () => {
  await rm(directory, { recursive: true, force: true });
});

const idOf = (letter: string) => letter.repeat(32);

function ago(hours: number): Date {
  return new Date(now.getTime() - hours * hour);
}

/** An upload as tus keeps it: the bytes and `<id>.json`, with the given creation and arrival times. */
async function addUpload(
  id: string,
  {
    size,
    received,
    created,
    arrived,
  }: { size: number; received: number; created: number; arrived: number },
) {
  await writeFile(join(directory, id), Buffer.alloc(received));
  await writeFile(
    join(directory, `${id}.json`),
    JSON.stringify({
      id,
      size,
      offset: 0,
      creation_date: ago(created).toISOString(),
      metadata: {},
    }),
  );
  await utimes(join(directory, id), ago(arrived), ago(arrived));
}

const stored = async () => (await readdir(directory)).sort();

function run(failures: { id: string; code: string | undefined }[] = []) {
  return removeStaleUploads({
    datastore: new FileStore({ directory }),
    directory,
    now,
    onFailed: (id, code) => failures.push({ id, code }),
  });
}

describe("removeStaleUploads", () => {
  it("removes an upload that arrived in full 24 hours ago, bytes and info file together", async () => {
    await addUpload(idOf("a"), { size: 10, received: 10, created: 30, arrived: 25 });
    expect(await run()).toBe(1);
    expect(await stored()).toEqual([]);
  });

  it("keeps one that arrived in full inside its 24 hours, even if it was created long ago", async () => {
    await addUpload(idOf("a"), { size: 10, received: 10, created: 40, arrived: 2 });
    await addUpload(idOf("b"), { size: 10, received: 10, created: 3, arrived: 1 });
    expect(await run()).toBe(0);
    expect(await stored()).toEqual([
      idOf("a"),
      `${idOf("a")}.json`,
      idOf("b"),
      `${idOf("b")}.json`,
    ]);
  });

  it("counts from the upload's creation when its bytes are older than that", async () => {
    await addUpload(idOf("a"), { size: 10, received: 10, created: 3, arrived: 40 });
    await addUpload(idOf("b"), { size: 10, received: 10, created: 26, arrived: 40 });
    expect(await run()).toBe(1);
    expect(await stored()).toEqual([idOf("a"), `${idOf("a")}.json`]);
  });

  it("leaves an upload alone, and reports it, when a file cannot be inspected", async () => {
    // A link that points at itself: the file exists but cannot be read (not "missing").
    await symlink(idOf("a"), join(directory, idOf("a")));
    await writeFile(join(directory, `${idOf("a")}.json`), "{}");
    await utimes(join(directory, `${idOf("a")}.json`), ago(30), ago(30));
    await addUpload(idOf("b"), { size: 10, received: 10, created: 30, arrived: 30 });
    const failures: { id: string; code: string | undefined }[] = [];
    expect(await run(failures)).toBe(1);
    expect(failures).toEqual([{ id: idOf("a"), code: "ELOOP" }]);
    expect(await stored()).toEqual([idOf("a"), `${idOf("a")}.json`]);
  });

  it("leaves an unfinished upload to tus", async () => {
    await addUpload(idOf("a"), { size: 10, received: 4, created: 80, arrived: 80 });
    expect(await run()).toBe(0);
    expect(await stored()).toHaveLength(2);
  });

  it("keeps an upload that is being completed right now", async () => {
    await addUpload(idOf("a"), { size: 10, received: 10, created: 60, arrived: 50 });
    await addUpload(idOf("b"), { size: 10, received: 10, created: 60, arrived: 50 });
    const release = claimUpload(idOf("a"));
    expect(release).toBeDefined();
    expect(await run()).toBe(1);
    expect(await stored()).toEqual([idOf("a"), `${idOf("a")}.json`]);
    release?.();
    // Given back: the id can be claimed again.
    claimUpload(idOf("a"))?.();
  });

  it("cleans an info file without bytes and bytes without an info file once they are old", async () => {
    await writeFile(join(directory, `${idOf("a")}.json`), "{}");
    await writeFile(join(directory, idOf("b")), "bytes");
    await writeFile(join(directory, `${idOf("c")}.json`), "{}");
    await writeFile(join(directory, idOf("d")), "bytes");
    for (const name of [`${idOf("a")}.json`, idOf("b")]) {
      await utimes(join(directory, name), ago(30), ago(30));
    }
    expect(await run()).toBe(2);
    expect(await stored()).toEqual([`${idOf("c")}.json`, idOf("d")]);
  });

  it("does not touch files that are not uploads", async () => {
    await writeFile(join(directory, "notes.txt"), "x");
    await utimes(join(directory, "notes.txt"), ago(90), ago(90));
    expect(await run()).toBe(0);
    expect(await stored()).toEqual(["notes.txt"]);
  });

  it("reports a removal that fails by id and error code, and still removes the others", async () => {
    // A folder where the bytes should be cannot be removed as a file.
    await mkdir(join(directory, idOf("a")));
    await writeFile(join(directory, `${idOf("a")}.json`), "{}");
    await utimes(join(directory, idOf("a")), ago(30), ago(30));
    await utimes(join(directory, `${idOf("a")}.json`), ago(30), ago(30));
    await addUpload(idOf("b"), { size: 10, received: 10, created: 30, arrived: 30 });
    const failures: { id: string; code: string | undefined }[] = [];
    expect(await run(failures)).toBe(1);
    expect(failures).toEqual([{ id: idOf("a"), code: expect.any(String) as unknown }]);
    expect(await stored()).toContain(idOf("a"));
    expect(await stored()).not.toContain(idOf("b"));
  });
});
