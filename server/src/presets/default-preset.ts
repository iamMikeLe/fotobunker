import type { Static } from "typebox";
import type { SettingsStore } from "../settings/store.js";
import { defaultPresetName } from "./presets.js";
import { PresetNameSchema } from "./schemas.js";
import { Value } from "typebox/value";

type PresetName = Static<typeof PresetNameSchema>;

const settingKey = "default_preset";

/** The default preset the admin chose, or Balanced until they choose one. */
export async function readDefaultPreset(store: SettingsStore): Promise<PresetName> {
  const stored = await store.get(settingKey);
  return Value.Check(PresetNameSchema, stored) ? stored : defaultPresetName;
}

export function writeDefaultPreset(store: SettingsStore, name: PresetName): Promise<void> {
  return store.set(settingKey, name, new Date());
}
