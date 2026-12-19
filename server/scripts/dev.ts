// Starts the server for development: a temporary data folder, a localhost address and a first admin.
// Run through `npm --prefix server run dev`. Anything you set in the environment wins. `npm start` and
// the Docker image never run this file, so the development password exists only here.
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

const developmentAdmin = { username: "admin", password: "development-password" };
const loopbackHosts = new Set(["localhost", "127.0.0.1", "::1", "[::1]"]);

const environment = process.env;
const port = environment["PORT"]?.trim() || "3000";
environment["HOST"] ||= "127.0.0.1";
environment["PUBLIC_URL"] ||= `http://localhost:${port}`;

let temporaryDirectory: string | undefined;
if (!environment["DATA_DIR"]) {
  temporaryDirectory = mkdtempSync(join(tmpdir(), "fotobunker-dev-"));
  environment["DATA_DIR"] = temporaryDirectory;
}

function hostnameOf(publicUrl: string): string | undefined {
  try {
    return new URL(publicUrl).hostname;
  } catch {
    return undefined;
  }
}

// The development admin is only created for a server that is reachable from this machine alone.
const publicHostname = hostnameOf(environment["PUBLIC_URL"]);
const isLocal =
  publicHostname !== undefined &&
  loopbackHosts.has(publicHostname) &&
  loopbackHosts.has(environment["HOST"]);
if (isLocal && !environment["ADMIN_USERNAME"] && !environment["ADMIN_PASSWORD"]) {
  environment["ADMIN_USERNAME"] = developmentAdmin.username;
  environment["ADMIN_PASSWORD"] = developmentAdmin.password;
  console.log(
    `Development sign-in: ${developmentAdmin.username} / ${developmentAdmin.password} (only on this machine)`,
  );
}

function removeTemporaryDirectory() {
  if (temporaryDirectory !== undefined)
    rmSync(temporaryDirectory, { recursive: true, force: true });
}
process.on("exit", removeTemporaryDirectory);
for (const signal of ["SIGINT", "SIGTERM"] as const) {
  process.on(signal, () => process.exit(0));
}

await import("../src/main.js");
