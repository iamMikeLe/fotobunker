// Starts the server for development: a temporary data folder, a localhost address and, in that folder
// only, a first admin. Run through `npm --prefix server run dev`. Anything you set in the environment
// wins. `npm start` and the Docker image never run this file, so the development password exists only
// here. Your own `DATA_DIR` or `DATABASE_URL` needs your own `ADMIN_USERNAME` and `ADMIN_PASSWORD`.
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { developmentAdmin, shouldAddDevelopmentAdmin } from "./dev-environment.js";

const environment = process.env;
const port = environment["PORT"]?.trim() || "3000";
environment["HOST"] ||= "127.0.0.1";
environment["PUBLIC_URL"] ||= `http://localhost:${port}`;

let temporaryDirectory: string | undefined;
if (!environment["DATA_DIR"]?.trim()) {
  temporaryDirectory = mkdtempSync(join(tmpdir(), "fotobunker-dev-"));
  environment["DATA_DIR"] = temporaryDirectory;
}

const addAdmin = shouldAddDevelopmentAdmin(environment, temporaryDirectory !== undefined);
if (addAdmin) {
  environment["ADMIN_USERNAME"] = developmentAdmin.username;
  environment["ADMIN_PASSWORD"] = developmentAdmin.password;
}

process.on("exit", () => {
  if (temporaryDirectory !== undefined)
    rmSync(temporaryDirectory, { recursive: true, force: true });
});
// When the server handles the signal itself (it closes the app and exits), these step aside.
for (const signal of ["SIGINT", "SIGTERM", "SIGHUP"] as const) {
  process.on(signal, () => {
    if (process.listenerCount(signal) === 1) process.exit(0);
  });
}

await import("../src/main.js");

if (addAdmin) {
  for (let attempt = 0; attempt < 50; attempt += 1) {
    const host = environment["HOST"] ?? "127.0.0.1";
    const address = host.includes(":") ? `[${host}]` : host;
    const listening = await fetch(`http://${address}:${port}/api/v1/health`).then(
      (response) => response.ok,
      () => false,
    );
    if (listening) {
      console.log(
        `Development sign-in: ${developmentAdmin.username} / ${developmentAdmin.password} (only on this machine)`,
      );
      break;
    }
    await new Promise((resolve) => setTimeout(resolve, 200));
  }
}
