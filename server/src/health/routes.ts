import { Type } from "typebox";
import type { RoutePlugin } from "../api/plugin.js";

const HealthResponse = Type.Object({ status: Type.Literal("ok") });

export const healthRoutes: RoutePlugin = (app, _options, done) => {
  app.get(
    "/health",
    {
      schema: {
        tags: ["health"],
        summary: "Health check",
        security: [],
        response: { 200: HealthResponse },
      },
    },
    () => ({ status: "ok" as const }),
  );
  done();
};
