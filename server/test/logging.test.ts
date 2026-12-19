import { readFile } from "node:fs/promises";
import { dirname, join } from "node:path";
import { Readable, Writable } from "node:stream";
import { fileURLToPath } from "node:url";
import { DrizzleQueryError } from "drizzle-orm/errors";
import { afterEach, describe, expect, it } from "vitest";
import { createTestApp, type TestApp } from "./helpers/app.js";
import { startPhotoUpload } from "./helpers/tus.js";

const sample = join(dirname(fileURLToPath(import.meta.url)), "../../samples/photo-sdr.jpg");

let testApp: TestApp | undefined;

afterEach(async () => {
  await testApp?.close();
  testApp = undefined;
});

interface LogLine {
  level: number;
  msg?: string;
  [key: string]: unknown;
}

const errorLevel = 50;

async function start(level = "info") {
  const lines: string[] = [];
  const logStream = new Writable({
    write(chunk: Buffer, _encoding, done) {
      lines.push(chunk.toString());
      done();
    },
  });
  testApp = await createTestApp({ environment: { LOG_LEVEL: level }, logStream });
  const entries = () => lines.flatMap((text) => text.split("\n").filter(Boolean)).map(parse);
  return { ...testApp, lines, entries };
}

function parse(line: string): LogLine {
  const entry: unknown = JSON.parse(line);
  if (typeof entry !== "object" || entry === null || !("level" in entry)) {
    throw new Error("not a log line");
  }
  return { ...entry, level: Number(entry.level) };
}

describe("logging", () => {
  it("logs a 500 with its error and nothing the client sent", async () => {
    const { app, entries, lines } = await start();
    app.post("/api/v1/boom", () => {
      throw new Error("kaboom");
    });
    const response = await app.inject({
      method: "POST",
      url: "/api/v1/boom?token=query-marker",
      headers: { authorization: "Bearer header-marker", "content-type": "application/json" },
      payload: { password: "body-marker" },
    });
    expect(response.statusCode).toBe(500);
    const failure = entries().find((entry) => entry.level >= errorLevel);
    expect(failure?.err).toMatchObject({ message: "kaboom" });
    expect(failure).toMatchObject({ method: "POST", route: "/api/v1/boom" });
    const everything = lines.join("");
    for (const marker of ["header-marker", "body-marker", "query-marker"]) {
      expect(everything).not.toContain(marker);
    }
  });

  it("keeps the values of a failed query out of the log", async () => {
    const { app, entries, lines } = await start();
    app.get("/api/v1/bad-insert", () => {
      throw new DrizzleQueryError("insert into users", ["param-marker"], new Error("it failed"));
    });
    const response = await app.inject({ method: "GET", url: "/api/v1/bad-insert" });
    expect(response.statusCode).toBe(500);
    expect(entries().find((entry) => entry.level >= errorLevel)?.err).toMatchObject({
      message: "it failed",
    });
    expect(lines.join("")).not.toContain("marker");
  });

  it("logs a failure of the upload storage as an error", async () => {
    const { app, entries, adminAuthorization } = await start();
    app.storage.write = () => Promise.reject(new Error("disk full"));
    const upload = await startPhotoUpload(app, await adminAuthorization(), await readFile(sample));
    expect((await upload.finish()).statusCode).toBe(500);
    expect(
      entries().find((entry) => entry.level >= errorLevel && entry.msg === "upload request failed")
        ?.err,
    ).toMatchObject({ message: "disk full" });
  });

  it("logs a file stream that fails after the answer began, as a warning", async () => {
    const { app, entries } = await start();
    app.get("/api/v1/broken-stream", (_request, reply) =>
      reply.send(
        Readable.from(
          (async function* () {
            yield "first chunk";
            await Promise.resolve();
            throw new Error("read failed");
          })(),
        ),
      ),
    );
    // The test client reports the destroyed answer as a failure; the log is what matters here.
    await app.inject({ method: "GET", url: "/api/v1/broken-stream" }).catch(() => undefined);
    const warning = entries().find((entry) => entry.level === 40);
    expect(warning?.err).toMatchObject({ message: "read failed" });
  });

  it("does not log a client that disconnects while a file streams", async () => {
    const { app, entries } = await start();
    app.get("/api/v1/hung-up", (_request, reply) =>
      reply.send(
        Readable.from(
          (async function* () {
            yield "first chunk";
            await Promise.resolve();
            throw Object.assign(new Error("closed"), { code: "ERR_STREAM_PREMATURE_CLOSE" });
          })(),
        ),
      ),
    );
    await app.inject({ method: "GET", url: "/api/v1/hung-up" }).catch(() => undefined);
    expect(entries().filter((entry) => entry.level >= 40)).toEqual([]);
  });

  it("does not log 4xx answers as errors and logs no requests by default", async () => {
    const { app, entries, lines } = await start();
    const response = await app.inject({ method: "GET", url: "/api/v1/media?secret=query-marker" });
    expect(response.statusCode).toBe(401);
    expect(entries().filter((entry) => entry.level >= errorLevel)).toEqual([]);
    expect(lines.join("")).not.toContain("incoming request");
    expect(lines.join("")).not.toContain("query-marker");
  });

  it("logs nothing below the chosen level", async () => {
    const { app, lines } = await start("silent");
    app.get("/api/v1/boom", () => {
      throw new Error("kaboom");
    });
    await app.inject({ method: "GET", url: "/api/v1/boom" });
    expect(lines).toEqual([]);
  });
});
