import { execFile } from "node:child_process";
import { createServer } from "node:http";
import type { Server } from "node:http";
import { afterEach, describe, expect, it } from "vitest";

interface Outcome {
  code: number | null;
  stderr: string;
}

function runSeed(args: string[], env: Record<string, string>): Promise<Outcome> {
  return new Promise((resolve) => {
    execFile(
      process.execPath,
      ["--import", "tsx", "scripts/seed.ts", ...args],
      {
        env: {
          PATH: process.env.PATH,
          SEED_ADMIN_USERNAME: "admin",
          SEED_ADMIN_PASSWORD: "admin-password-1",
          ...env,
        },
      },
      (error, _stdout, stderr) => {
        resolve({
          code: error === null ? 0 : typeof error.code === "number" ? error.code : null,
          stderr,
        });
      },
    );
  });
}

describe("the demo data script", () => {
  let stub: Server | undefined;
  afterEach(() => {
    stub?.close();
    stub = undefined;
  });

  it("asks for a demo password when the server is not local", async () => {
    const outcome = await runSeed(["--allow-remote"], { SEED_SERVER_URL: "http://example.com" });
    expect(outcome.code).toBe(1);
    expect(outcome.stderr).toContain("SEED_DEMO_PASSWORD");
  });

  it("uses the built-in demo password on a local server and the given one when set", async () => {
    const passwords: string[] = [];
    stub = createServer((request, response) => {
      let body = "";
      request.on("data", (chunk: Buffer) => (body += chunk.toString()));
      request.on("end", () => {
        const sent: unknown = JSON.parse(body);
        if (request.url === "/api/v1/auth/login") {
          response.setHeader("content-type", "application/json");
          response.end(JSON.stringify({ accessToken: "token" }));
        } else {
          if (typeof sent === "object" && sent !== null && "password" in sent) {
            passwords.push(String(sent.password));
          }
          response.statusCode = 500;
          response.end("stop");
        }
      });
    });
    const started = stub;
    const port = await new Promise<number>((resolve) => {
      started.listen(0, "127.0.0.1", () => {
        const address = started.address();
        resolve(typeof address === "object" && address !== null ? address.port : 0);
      });
    });
    const url = `http://127.0.0.1:${String(port)}`;
    await runSeed([], { SEED_SERVER_URL: url });
    await runSeed([], { SEED_SERVER_URL: url, SEED_DEMO_PASSWORD: "chosen-password-1" });
    expect(passwords).toEqual(["demo-password-1234", "chosen-password-1"]);
  });
});
