import { Type } from "typebox";
import { component } from "../api/components.js";

// Request bodies use the plain schema; only responses use the named reference.
export const PresetNameSchema = Type.Union(
  [Type.Literal("space_saver"), Type.Literal("balanced"), Type.Literal("high_quality")],
  { description: "The preset the phone uses to shrink a file" },
);
export const presetNameComponent = component("PresetName", PresetNameSchema);
export const PresetName = presetNameComponent.ref;

const BitrateRange = Type.Object(
  {
    minMegabitsPerSecond: Type.Number({ minimum: 0 }),
    maxMegabitsPerSecond: Type.Number({ minimum: 0 }),
  },
  { description: "Variable bitrate range; min equals max when the preset names one value" },
);

export const presetComponent = component(
  "Preset",
  Type.Object({
    name: PresetName,
    label: Type.String(),
    photoLongSidePixels: Type.Union([Type.Integer({ minimum: 1 }), Type.Null()], {
      description: "Null keeps the full size",
    }),
    photoWebpQuality: Type.Integer({ minimum: 1, maximum: 100, description: "WebP quality" }),
    hdrPhotoJpegQuality: Type.Integer({
      minimum: 1,
      maximum: 100,
      description: "Ultra HDR JPEG quality, used for HDR photos on Android 14 and later",
    }),
    videoHeightPixels: Type.Integer({ minimum: 1, description: "HEVC output height" }),
    videoBitrate30fps: BitrateRange,
    videoBitrate60fps: BitrateRange,
  }),
);
export const Preset = presetComponent.ref;

export const PresetList = Type.Object({
  defaultPreset: PresetName,
  presets: Type.Array(Preset),
});

export const AdminSettings = Type.Object({ defaultPreset: PresetName });
export const UpdateAdminSettingsBody = Type.Object({
  defaultPreset: Type.Optional(PresetNameSchema),
});
