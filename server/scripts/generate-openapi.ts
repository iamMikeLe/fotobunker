import { readFile, writeFile, mkdir } from "node:fs/promises";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { buildApp } from "../src/app.js";

const specPath = resolve(dirname(fileURLToPath(import.meta.url)), "../../openapi/api.yaml");
const checkOnly = process.argv.includes("--check");

const app = buildApp();
await app.ready();
const generated = app.swagger({ yaml: true });
await app.close();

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
