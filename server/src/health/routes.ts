import type { RoutePlugin } from "../api/plugin.js";
import { HealthResponse } from "./schemas.js";

export const healthRoutes: RoutePlugin = (app, _options, done) => {
  app.get(
    "/health",
    {
      config: { auth: "public" },
      schema: {
        tags: ["health"],
        operationId: "getHealth",
        summary: "Health check",
        security: [],
        response: { 200: HealthResponse },
      },
    },
    () => ({ status: "ok" as const }),
  );
  done();
};
