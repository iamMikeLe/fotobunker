import { buildApp } from "./app.js";
import { ConfigError, loadConfig } from "./config/config.js";

try {
  const config = loadConfig(process.env);
  const app = buildApp(config);
  await app.listen({ port: config.port, host: config.host });
  console.log(`Fotobunker server listening on ${config.host}:${String(config.port)}`);
} catch (error) {
  console.error(error instanceof ConfigError ? `Configuration error: ${error.message}` : error);
  process.exitCode = 1;
}
