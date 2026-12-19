import { TypeBoxValidatorCompiler, type TypeBoxTypeProvider } from "@fastify/type-provider-typebox";
import Fastify from "fastify";
import { mkdirSync } from "node:fs";
import { rm } from "node:fs/promises";
import { join } from "node:path";
import type { Writable } from "node:stream";
import { albumRoutes } from "./albums/routes.js";
import { registerApiComponents } from "./api/register-components.js";
import { registerErrorHandling } from "./api/errors.js";
import { logController, loggerOptions } from "./api/logging.js";
import { openapiRoutes, registerOpenapi } from "./api/openapi.js";
import { registerSecurityHeaders } from "./api/security-headers.js";
import { authenticateRequest } from "./auth/hooks.js";
import { startSessionSweep } from "./auth/expired-sessions.js";
import { createFirstAdmin } from "./auth/first-run.js";
import { createAuthService, type AuthService } from "./auth/service.js";
import { createAuthStore } from "./auth/store.js";
import { createSettingsStore } from "./settings/store.js";
import { authRoutes } from "./auth/routes.js";
import type { Config } from "./config/config.js";
import { openDatabase, type Database } from "./database/connection.js";
import { migrateDatabase } from "./database/migrate.js";
import { healthRoutes } from "./health/routes.js";
import { createLibraryStore } from "./media/library-store.js";
import { mediaRoutes } from "./media/routes.js";
import { startTrashSweep } from "./media/trash.js";
import { presetRoutes } from "./presets/routes.js";
import { createMediaHandlers } from "./processing/media-jobs.js";
import { createJobQueue, type JobQueue } from "./processing/queue.js";
import { createLocalDiskStorage } from "./storage/local-disk.js";
import type { Storage } from "./storage/storage.js";
import { removeStaleTemporaryFiles } from "./storage/stale-temporary-files.js";
import { streamingRoutes } from "./streaming/routes.js";
import { storageRoutes } from "./storage/routes.js";
import { uploadRoutes } from "./uploads/routes.js";
import { removeUploadsOf } from "./uploads/user-uploads.js";
import { startPurgeSweep } from "./users/purge.js";
import { createPurgeStore } from "./users/purge-store.js";
import { userRoutes } from "./users/routes.js";

declare module "fastify" {
  interface FastifyInstance {
    config: Config;
    database: Database;
    auth: AuthService;
    /** Background work: thumbnails and video posters. */
    jobQueue: JobQueue;
    /** Where the library files and thumbnails are kept. */
    storage: Storage;
  }
}

/**
 * Builds the app. The data folder and its `library/` and `cache/` folders are created now; the
 * database migrations run when the app becomes ready, followed by the first admin and the job queue, and the database closes with the app.
 */
export function buildApp(config: Config, logStream?: Writable) {
  const app = Fastify({
    logger: loggerOptions(config.logLevel, logStream),
    // Request logs would carry URLs; errors are logged where they happen.
    logController,
    // Idle and streaming connections must not hold up the close; uploads resume and streams restart.
    forceCloseConnections: true,
    trustProxy: config.trustProxy,
  }).withTypeProvider<TypeBoxTypeProvider>();
  mkdirSync(join(config.dataDirectory, "library"), { recursive: true });
  mkdirSync(join(config.dataDirectory, "cache"), { recursive: true });
  const database = openDatabase(config.databaseUrl, (error) => {
    app.log.error({ err: error }, "database connection failed");
  });
  app.decorate("config", config);
  app.decorate("database", { getter: () => database });
  const authStore = createAuthStore(database);
  const authService = createAuthService({
    store: authStore,
    settings: createSettingsStore(database),
  });
  app.decorate("auth", authService);
  app.decorateRequest("auth", undefined);
  const temporaryDirectory = join(config.dataDirectory, "cache", ".tmp");
  const storage = createLocalDiskStorage(config.dataDirectory);
  app.decorate("storage", storage);
  const jobQueue = createJobQueue({
    database,
    // Below the 10 seconds Docker waits before it kills the container
    shutdownGraceMs: 5000,
    log: app.log,
    onError: (error) => {
      app.log.error({ err: error }, "removing old jobs failed");
    },
    handlers: createMediaHandlers(storage, temporaryDirectory, (mediaId) =>
      createLibraryStore(database).exists(mediaId),
    ),
  });
  app.decorate("jobQueue", jobQueue);
  app.addHook("onReady", () => migrateDatabase(database));
  app.addHook("onReady", async () => {
    await authService.start();
    await createFirstAdmin(authStore, config.admin, new Date());
  });
  app.addHook("onReady", async () => {
    // Leftovers of a job that was killed mid-way
    await rm(temporaryDirectory, { recursive: true, force: true });
    await removeStaleTemporaryFiles(config.dataDirectory);
    await jobQueue.start();
  });
  let stopTrashSweep: (() => Promise<void>) | undefined;
  app.addHook("onReady", () => {
    stopTrashSweep = startTrashSweep(
      {
        library: createLibraryStore(database),
        storage,
        // The error code only: the message holds the path of the file
        onItemFailed: (item, error) => {
          const code = error instanceof Error && "code" in error ? error.code : undefined;
          app.log.warn({ mediaId: item.id, code }, "removing the files of an expired item failed");
        },
      },
      (error) => {
        app.log.error({ err: error }, "removing expired trash failed");
      },
    );
  });
  let stopPurgeSweep: (() => Promise<void>) | undefined;
  app.addHook("onReady", () => {
    stopPurgeSweep = startPurgeSweep(
      {
        store: createPurgeStore(database),
        storage,
        removeUploads: (userId) => removeUploadsOf(join(config.dataDirectory, "uploads"), userId),
        // Ids and the error code only: messages can hold a path
        onFailed: (userId, code) => {
          app.log.warn({ userId, code }, "deleting a removed user failed");
        },
      },
      (error) => {
        app.log.error({ err: error }, "deleting removed users failed");
      },
    );
  });
  let stopSessionSweep: (() => Promise<void>) | undefined;
  app.addHook("onReady", () => {
    stopSessionSweep = startSessionSweep(authStore, (error) => {
      app.log.error({ err: error }, "removing expired sessions failed");
    });
  });
  // Closing runs the hooks in reverse order: the queue stops before the database closes.
  app.addHook("onClose", () => database.close());
  app.addHook("onClose", () => stopTrashSweep?.());
  app.addHook("onClose", () => stopSessionSweep?.());
  app.addHook("onClose", () => stopPurgeSweep?.());
  app.addHook("onClose", () => jobQueue.stop());
  app.setValidatorCompiler(TypeBoxValidatorCompiler);

  registerErrorHandling(app);
  registerSecurityHeaders(app);

  registerOpenapi(app);
  registerApiComponents(app);
  app.register(
    (api, _options, done) => {
      api.addHook("onRequest", authenticateRequest);
      api.register(healthRoutes);
      api.register(openapiRoutes);
      api.register(authRoutes);
      api.register(userRoutes);
      api.register(uploadRoutes);
      api.register(mediaRoutes);
      api.register(streamingRoutes);
      api.register(albumRoutes);
      api.register(presetRoutes);
      api.register(storageRoutes);
      done();
    },
    { prefix: "/api/v1" },
  );
  return app;
}
