import { mkdtemp, rm } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { buildApp } from "../../src/app.js";

export interface TestApp {
  app: ReturnType<typeof buildApp>;
  dataDirectory: string;
  databasePath: string;
  close: () => Promise<void>;
}

/**
 * Builds the app next to a temporary data folder and SQLite file path.
 * Call `close` in `afterEach`: it stops the app and deletes the folder.
 * The app takes no configuration yet; once it does, pass these paths in here.
 */
export async function createTestApp(): Promise<TestApp> {
  const dataDirectory = await mkdtemp(join(tmpdir(), "fotobunker-test-"));
  const databasePath = join(dataDirectory, "fotobunker.db");
  const app = buildApp();
  return {
    app,
    dataDirectory,
    databasePath,
    close: async () => {
      await app.close();
      await rm(dataDirectory, { recursive: true, force: true });
    },
  };
}
