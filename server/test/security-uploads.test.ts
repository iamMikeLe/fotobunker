import { createHash } from "node:crypto";
import { readdir, readFile } from "node:fs/promises";
import { dirname, join, relative } from "node:path";
import { fileURLToPath } from "node:url";
import { afterEach, expect, it } from "vitest";
import { describeOnEachDatabase } from "./helpers/databases.js";
import type { TestApp } from "./helpers/app.js";
import { addUser, seedMedia } from "./helpers/library.js";

const sample = join(dirname(fileURLToPath(import.meta.url)), "../../samples/photo-sdr.jpg");

function encodeMetadata(fields: Record<string, string>): string {
  return Object.entries(fields)
    .map(([key, value]) => `${key} ${Buffer.from(value).toString("base64")}`)
    .join(",");
}

describeOnEachDatabase("security: uploads and files", (open) => {
  let testApp: TestApp | undefined;

  afterEach(async () => {
    await testApp?.close();
    testApp = undefined;
  });

  async function start() {
    testApp = await open();
    await testApp.app.ready();
    const { app } = testApp;
    const ana = await addUser(app, "ana");

    /** Sends the whole file in one chunk and resolves to the answer of that chunk. */
    async function upload(bytes: Buffer, extraFields: Record<string, string> = {}) {
      const fields = {
        sha256: createHash("sha256").update(bytes).digest("hex"),
        taken_at: "2024-06-15T10:30:00+02:00",
        timezone: "Europe/Paris",
        kind: "photo",
        mime: "image/jpeg",
        width: "4080",
        height: "3060",
        original_bytes: String(bytes.length + 1000),
        preset: "balanced",
        ...extraFields,
      };
      const created = await app.inject({
        method: "POST",
        url: "/api/v1/uploads",
        headers: {
          authorization: ana.authorization,
          "tus-resumable": "1.0.0",
          "upload-length": String(bytes.length),
          "upload-metadata": encodeMetadata(fields),
        },
      });
      expect(created.statusCode).toBe(201);
      return app.inject({
        method: "PATCH",
        url: new URL(String(created.headers["location"])).pathname,
        headers: {
          authorization: ana.authorization,
          "tus-resumable": "1.0.0",
          "upload-offset": "0",
          "content-type": "application/offset+octet-stream",
        },
        payload: bytes,
      });
    }

    const timeline = async () =>
      (
        await app.inject({
          method: "GET",
          url: "/api/v1/media",
          headers: { authorization: ana.authorization },
        })
      ).json<{ items: { id: string }[] }>().items;

    async function filesUnder(folder: string): Promise<string[]> {
      const root = join(testApp?.dataDirectory ?? "", folder);
      const entries = await readdir(root, { recursive: true, withFileTypes: true }).catch(() => []);
      return entries
        .filter((entry) => entry.isFile())
        .map((entry) => relative(root, join(entry.parentPath, entry.name)));
    }

    return { app, ana, upload, timeline, filesUnder };
  }

  it("refuses an upload whose bytes are not an image or a video, whatever it declares", async () => {
    const { upload, timeline, filesUnder } = await start();
    const notMedia = [
      Buffer.from("#!/bin/sh\necho not an image\n".repeat(20)),
      Buffer.from("<html><script>alert(1)</script></html>".repeat(20)),
      Buffer.from("%PDF-1.7\n".repeat(50)),
    ];
    for (const bytes of notMedia) {
      expect((await upload(bytes)).statusCode).toBe(415);
      expect((await upload(bytes, { kind: "video", mime: "video/mp4" })).statusCode).toBe(415);
    }
    expect(await timeline()).toEqual([]);
    expect(await filesUnder("library")).toEqual([]);
  });

  it("files and serves an upload under the type found in its bytes, not the declared one", async () => {
    const { app, ana, upload, timeline } = await start();
    const response = await upload(await readFile(sample), { mime: "text/html" });
    expect(response.statusCode).toBe(204);
    const items = await timeline();
    expect(items).toHaveLength(1);
    const file = await app.inject({
      method: "GET",
      url: `/api/v1/media/${items[0]?.id ?? ""}/file`,
      headers: { authorization: ana.authorization },
    });
    expect(file.headers["content-type"]).toBe("image/jpeg");
    expect(JSON.stringify(items)).not.toContain("text/html");
  });

  it("builds the path from ids and dates, never from a file name the client sends", async () => {
    const { upload, timeline, filesUnder } = await start();
    const bytes = await readFile(sample);
    const hostile = {
      filename: "../../../escape/evil-name.sh",
      name: "..\\..\\evil-name.sh",
      path: "/etc/evil-name",
      extension: "sh",
    };
    const response = await upload(bytes, hostile);
    expect(response.statusCode).toBe(204);
    const [item] = await timeline();
    const files = await filesUnder("library");
    expect(files).toHaveLength(1);
    expect(files[0]).toMatch(
      new RegExp(`^ana/2024/06/20240615_103000_${item?.id ?? "x"}\\.jpe?g$`),
    );
    // Nothing was written anywhere with the client's names, inside the data folder or above it.
    const everything = [...(await filesUnder("")), ...(await filesUnder("../"))];
    expect(everything.some((name) => name.includes("evil-name") || name.endsWith(".sh"))).toBe(
      false,
    );
  });

  it("serves files with a sandboxing CSP and nosniff, even for content that browsers would run", async () => {
    const { app, ana } = await start();
    const { id } = await seedMedia(app, ana, {
      content: Buffer.from("<html><script>alert(1)</script></html>"),
      mime: "text/html",
      withCache: true,
    });
    for (const route of ["file", "thumb", "preview"]) {
      const response = await app.inject({
        method: "GET",
        url: `/api/v1/media/${id}/${route}`,
        headers: { authorization: ana.authorization },
      });
      expect(response.statusCode, route).toBe(200);
      expect(response.headers["x-content-type-options"], route).toBe("nosniff");
      expect(response.headers["content-security-policy"], route).toContain("sandbox");
      expect(response.headers["content-security-policy"], route).toContain("default-src 'none'");
      expect(response.headers["cache-control"], route).toContain("private");
    }
  });
});
