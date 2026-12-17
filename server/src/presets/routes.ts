import { adminErrors, authenticatedErrors, notImplemented } from "../api/errors.js";
import type { RoutePlugin } from "../api/plugin.js";
import { AdminSettings, PresetList, UpdateAdminSettingsBody } from "./schemas.js";

export const presetRoutes: RoutePlugin = (app, _options, done) => {
  app.get(
    "/presets",
    {
      schema: {
        tags: ["presets"],
        summary: "The optimisation presets and the default the admin chose",
        response: { 200: PresetList, ...authenticatedErrors },
      },
    },
    (_request, reply) => notImplemented(reply),
  );

  app.get(
    "/admin/settings",
    {
      schema: {
        tags: ["presets"],
        summary: "Server settings (admin only)",
        response: { 200: AdminSettings, ...adminErrors },
      },
    },
    (_request, reply) => notImplemented(reply),
  );

  app.patch(
    "/admin/settings",
    {
      schema: {
        tags: ["presets"],
        summary: "Change the default preset (admin only)",
        body: UpdateAdminSettingsBody,
        response: { 200: AdminSettings, ...adminErrors },
      },
    },
    (_request, reply) => notImplemented(reply),
  );
  done();
};
