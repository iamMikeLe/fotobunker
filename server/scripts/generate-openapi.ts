import { mkdtemp, readFile, rm, writeFile, mkdir } from "node:fs/promises";
import { tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { buildApp } from "../src/app.js";
import { loadConfig } from "../src/config/config.js";

const specPath = resolve(dirname(fileURLToPath(import.meta.url)), "../../openapi/api.yaml");
const checkOnly = process.argv.includes("--check");

// The app opens a database while it starts, so it gets a throwaway data folder
const dataDirectory = await mkdtemp(join(tmpdir(), "fotobunker-openapi-"));
const app = buildApp(loadConfig({ PUBLIC_URL: "http://localhost:3000", DATA_DIR: dataDirectory }));
await app.ready();
const generated = app.swagger({ yaml: true });
await app.close();
await rm(dataDirectory, { recursive: true, force: true });

if (checkOnly) {
  const committed = await readFile(specPath, "utf8").catch(() => "");
  if (committed !== generated) {
    console.error("openapi/api.yaml is out of date. Run: npm --prefix server run openapi:generate");
    process.exit(1);
  }
  console.log("openapi/api.yaml is up to date");
} else {
  await mkdir(dirname(specPath), { recursive: true });
  await writeFile(specPath, generated);
  console.log(`Wrote ${specPath}`);
}
