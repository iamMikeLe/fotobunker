import { adminErrors, authenticatedErrors } from "../api/errors.js";
import type { RoutePlugin } from "../api/plugin.js";
import { signedInUser } from "../api/signed-in-user.js";
import { createLibraryStore } from "../media/library-store.js";
import { createUserStore } from "../users/store.js";
import { buildAdminStorageReport } from "./admin-report.js";
import { summarizeOwnStorage } from "./own-usage.js";
import { AdminStorage, OwnStorage } from "./schemas.js";

export const storageRoutes: RoutePlugin = (app, _options, done) => {
  const userStore = createUserStore(app.database);
  const library = createLibraryStore(app.database);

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
    async (request) => {
      const user = signedInUser(request);
      return summarizeOwnStorage(await library.usageOf(user.id), user.quotaBytes);
    },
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
