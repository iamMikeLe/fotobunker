import { adminErrors, authenticatedErrors, notImplemented } from "../api/errors.js";
import type { RoutePlugin } from "../api/plugin.js";
import { AdminSettings, PresetList, UpdateAdminSettingsBody } from "./schemas.js";

export const presetRoutes: RoutePlugin = (app, _options, done) => {
  app.get(
    "/presets",
    {
      schema: {
        tags: ["presets"],
        operationId: "listPresets",
        summary: "The optimisation presets and the default the admin chose",
        response: { 200: PresetList, ...authenticatedErrors },
      },
    },
    (_request, reply) => notImplemented(reply),
  );

  app.get(
    "/admin/settings",
    {
      config: { auth: "admin" },
      schema: {
        tags: ["presets"],
        operationId: "getAdminSettings",
        summary: "Server settings (admin only)",
        response: { 200: AdminSettings, ...adminErrors },
      },
    },
    (_request, reply) => notImplemented(reply),
  );

  app.patch(
    "/admin/settings",
    {
      config: { auth: "admin" },
      schema: {
        tags: ["presets"],
        operationId: "updateAdminSettings",
        summary: "Change the default preset (admin only)",
        body: UpdateAdminSettingsBody,
        response: { 200: AdminSettings, ...adminErrors },
      },
    },
    (_request, reply) => notImplemented(reply),
  );
  done();
};
