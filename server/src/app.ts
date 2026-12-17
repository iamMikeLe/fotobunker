import { TypeBoxValidatorCompiler, type TypeBoxTypeProvider } from "@fastify/type-provider-typebox";
import Fastify from "fastify";
import { mkdirSync } from "node:fs";
import { join } from "node:path";
import { albumRoutes } from "./albums/routes.js";
import { registerApiComponents } from "./api/register-components.js";
import { registerErrorHandling } from "./api/errors.js";
import { openapiRoutes, registerOpenapi } from "./api/openapi.js";
import { authRoutes } from "./auth/routes.js";
import type { Config } from "./config/config.js";
import { openDatabase, type Database } from "./database/connection.js";
import { migrateDatabase } from "./database/migrate.js";
import { healthRoutes } from "./health/routes.js";
import { mediaRoutes } from "./media/routes.js";
import { presetRoutes } from "./presets/routes.js";
import { storageRoutes } from "./storage/routes.js";
import { uploadRoutes } from "./uploads/routes.js";
import { userRoutes } from "./users/routes.js";

declare module "fastify" {
  interface FastifyInstance {
    config: Config;
    database: Database;
  }
}

/**
 * Builds the app. The data folder and its `library/` and `cache/` folders are created now; the
 * database migrations run when the app becomes ready, and the database closes with the app.
 */
export function buildApp(config: Config) {
  const app = Fastify({ logger: false }).withTypeProvider<TypeBoxTypeProvider>();
  mkdirSync(join(config.dataDirectory, "library"), { recursive: true });
  mkdirSync(join(config.dataDirectory, "cache"), { recursive: true });
  const database = openDatabase(config.databaseUrl, (error) => {
    app.log.error({ err: error }, "database connection failed");
  });
  app.decorate("config", config);
  app.decorate("database", { getter: () => database });
  app.addHook("onReady", () => migrateDatabase(database));
  app.addHook("onClose", () => database.close());
  app.setValidatorCompiler(TypeBoxValidatorCompiler);

  registerErrorHandling(app);

  registerOpenapi(app);
  registerApiComponents(app);
  app.register(
    (api, _options, done) => {
      api.register(healthRoutes);
      api.register(openapiRoutes);
      api.register(authRoutes);
      api.register(userRoutes);
      api.register(uploadRoutes);
      api.register(mediaRoutes);
      api.register(albumRoutes);
      api.register(presetRoutes);
      api.register(storageRoutes);
      done();
    },
    { prefix: "/api/v1" },
  );
  return app;
}
