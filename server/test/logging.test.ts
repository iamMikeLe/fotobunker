import { Writable } from "node:stream";
import { afterEach, describe, expect, it } from "vitest";
import { users } from "../src/database/schema.sqlite.js";
import { createTestApp, type TestApp } from "./helpers/app.js";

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
  return JSON.parse(line) as LogLine;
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
      // "admin" exists already, so the unique username fails and the failed query holds the markers
      if (app.database.dialect !== "sqlite") throw new Error("SQLite only");
      app.database.db
        .insert(users)
        .values({
          id: "id-marker",
          username: "admin",
          passwordHash: "hash-marker",
          role: "user",
          createdAt: new Date(),
        })
        .run();
    });
    const response = await app.inject({ method: "GET", url: "/api/v1/bad-insert" });
    expect(response.statusCode).toBe(500);
    expect(entries().find((entry) => entry.level >= errorLevel)?.err).toMatchObject({
      message: expect.stringContaining("UNIQUE") as unknown,
    });
    expect(lines.join("")).not.toContain("-marker");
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
