import { Type } from "typebox";

export const PresetName = Type.Union(
  [Type.Literal("space_saver"), Type.Literal("balanced"), Type.Literal("high_quality")],
  { description: "The preset the phone uses to shrink a file" },
);

export const Preset = Type.Object({
  name: PresetName,
  label: Type.String(),
  photoLongSidePixels: Type.Union([Type.Integer({ minimum: 1 }), Type.Null()], {
    description: "Null keeps the full size",
  }),
  photoQuality: Type.Integer({ minimum: 1, maximum: 100 }),
  videoHeightPixels: Type.Integer({ minimum: 1 }),
  videoMaxMegabitsPerSecond: Type.Integer({ minimum: 1 }),
});

export const PresetList = Type.Object({
  defaultPreset: PresetName,
  presets: Type.Array(Preset),
});

export const AdminSettings = Type.Object({ defaultPreset: PresetName });
export const UpdateAdminSettingsBody = Type.Partial(AdminSettings);
