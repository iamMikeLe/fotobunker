import { adminErrors, authenticatedErrors } from "../api/errors.js";
import type { RoutePlugin } from "../api/plugin.js";
import { createSettingsStore } from "../settings/store.js";
import { readDefaultPreset, writeDefaultPreset } from "./default-preset.js";
import { presets } from "./presets.js";
import { AdminSettings, PresetList, UpdateAdminSettingsBody } from "./schemas.js";

export const presetRoutes: RoutePlugin = (app, _options, done) => {
  const store = createSettingsStore(app.database);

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
    async () => ({ defaultPreset: await readDefaultPreset(store), presets }),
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
    async () => ({ defaultPreset: await readDefaultPreset(store) }),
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
    async (request) => {
      if (request.body.defaultPreset !== undefined) {
        await writeDefaultPreset(store, request.body.defaultPreset);
      }
      return { defaultPreset: await readDefaultPreset(store) };
    },
  );
  done();
};
