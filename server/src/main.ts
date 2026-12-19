import { buildApp } from "./app.js";
import { ConfigError, loadConfig } from "./config/config.js";
import { handleShutdownSignals } from "./shutdown.js";

function describeFailure(error: unknown, dataDirectory: string | undefined): string {
  if (error instanceof ConfigError) return `Configuration error: ${error.message}`;
  if (error instanceof Error && "code" in error) {
    if (error.code === "EACCES" && "syscall" in error && error.syscall === "listen") {
      return `Cannot listen on the port: ${error.message}. Use a port above 1023 or allow it.`;
    }
    if (error.code === "EACCES" || error.code === "EPERM") {
      return `Cannot write to DATA_DIR (${dataDirectory ?? "unknown"}): ${error.message}. The container runs as uid 1000; give that user the folder.`;
    }
    if (error.code === "EADDRINUSE") return `Cannot listen: ${error.message}. Change PORT.`;
  }
  return error instanceof Error ? (error.stack ?? error.message) : String(error);
}

let dataDirectory: string | undefined;
let app: ReturnType<typeof buildApp> | undefined;
try {
  const config = loadConfig(process.env);
  dataDirectory = config.dataDirectory;
  app = buildApp(config);
  await app.listen({ port: config.port, host: config.host });
  const runningApp = app;
  handleShutdownSignals({
    signals: process,
    close: () => runningApp.close(),
    exit: (code) => process.exit(code),
    timeoutMs: 8000,
    log: {
      info: (message) => {
        console.log(message);
      },
      error: (message) => {
        console.error(message);
      },
    },
  });
  console.log(`Fotobunker server listening on ${config.host}:${String(config.port)}`);
} catch (error) {
  console.error(describeFailure(error, dataDirectory));
  await app?.close().catch(() => undefined);
  process.exitCode = 1;
}
