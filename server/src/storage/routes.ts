import { adminErrors, authenticatedErrors, notImplemented } from "../api/errors.js";
import type { RoutePlugin } from "../api/plugin.js";
import { createUserStore } from "../users/store.js";
import { buildAdminStorageReport } from "./admin-report.js";
import { AdminStorage, OwnStorage } from "./schemas.js";

export const storageRoutes: RoutePlugin = (app, _options, done) => {
  const userStore = createUserStore(app.database);

  app.get(
    "/me/storage",
    {
      schema: {
        tags: ["storage"],
        operationId: "getMyStorage",
        summary: "Space used, space saved by optimising, and the quota",
        response: { 200: OwnStorage, ...authenticatedErrors },
      },
    },
    (_request, reply) => notImplemented(reply),
  );

  app.get(
    "/admin/storage",
    {
      config: { auth: "admin" },
      schema: {
        tags: ["storage"],
        operationId: "getAdminStorage",
        summary: "Storage use of the whole server and of each user (admin only)",
        response: { 200: AdminStorage, ...adminErrors },
      },
    },
    () => buildAdminStorageReport(userStore, app.config.dataDirectory),
  );
  done();
};
