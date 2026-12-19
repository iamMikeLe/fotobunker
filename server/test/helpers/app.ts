import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import type { Writable } from "node:stream";
import { buildApp } from "../../src/app.js";
import { loadConfig } from "../../src/config/config.js";

export interface TestApp {
  app: ReturnType<typeof buildApp>;
  dataDirectory: string;
  databasePath: string;
  /** Signs in as the default admin and returns an `Authorization` header value. */
  adminAuthorization: () => Promise<string>;
  close: () => Promise<void>;
}

/**
 * Builds the app next to a temporary data folder and SQLite file path.
 * The first admin is created on startup. Call `close` in `afterEach`: it stops the app and deletes the folder.
 * The paths go into the app's config, so the app never touches a real data folder.
 */
export interface TestAppOptions {
  /** Overrides for the environment variables; `undefined` removes one. By default the first admin is `admin` / `correct-horse`. */
  environment?: Record<string, string | undefined>;
  /** Where the log goes. The log is off (`LOG_LEVEL=silent`) unless the test sets a level. */
  logStream?: Writable;
}

export async function createTestApp(options: TestAppOptions = {}): Promise<TestApp> {
  const dataDirectory = await mkdtemp(join(tmpdir(), "fotobunker-test-"));
  const databasePath = join(dataDirectory, "fotobunker.db");
  const app = buildApp(
    loadConfig({
      PUBLIC_URL: "http://localhost:3000",
      DATA_DIR: dataDirectory,
      DATABASE_URL: databasePath,
      ADMIN_USERNAME: "admin",
      ADMIN_PASSWORD: "correct-horse",
      LOG_LEVEL: "silent",
      ...options.environment,
    }),
    options.logStream,
  );
  return {
    app,
    adminAuthorization: async () => {
      const response = await app.inject({
        method: "POST",
        url: "/api/v1/auth/login",
        payload: { username: "admin", password: "correct-horse" },
      });
      return `Bearer ${response.json<{ accessToken: string }>().accessToken}`;
    },
    dataDirectory,
    databasePath,
    close: async () => {
      await app.close();
      await rm(dataDirectory, { recursive: true, force: true });
    },
  };
}
