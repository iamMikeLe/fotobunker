import Fastify from "fastify";
import { healthRoutes } from "./health/routes.js";

export function buildApp() {
  const app = Fastify({ logger: false });
  app.register(healthRoutes, { prefix: "/api/v1" });
  return app;
}
