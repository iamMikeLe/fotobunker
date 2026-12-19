import { buildApp } from "./app.js";
import { loadConfig } from "./config/config.js";
import { handleShutdownSignals } from "./shutdown.js";
import { describeFailure } from "./startup-failure.js";

let dataDirectory: string | undefined;
let app: ReturnType<typeof buildApp> | undefined;
try {
  const config = loadConfig(process.env);
  dataDirectory = config.dataDirectory;
  const startedApp = buildApp(config);
  app = startedApp;
  // Before listening, so a stop signal during start-up also closes the app and exits 0.
  handleShutdownSignals({
    signals: process,
    close: () => startedApp.close(),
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
  await startedApp.listen({ port: config.port, host: config.host });
  console.log(`Fotobunker server listening on ${config.host}:${String(config.port)}`);
} catch (error) {
  console.error(describeFailure(error, dataDirectory));
  await app?.close().catch(() => undefined);
  process.exitCode = 1;
}
