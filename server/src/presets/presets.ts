import type { Static } from "typebox";
import type { Preset, PresetName } from "./schemas.js";

type PresetValues = Static<typeof Preset>;

export const defaultPresetName: Static<typeof PresetName> = "balanced";

const bitrate = (minMegabitsPerSecond: number, maxMegabitsPerSecond = minMegabitsPerSecond) => ({
  minMegabitsPerSecond,
  maxMegabitsPerSecond,
});

/** The values from the quality table in `docs/decisions.md`. */
export const presets: PresetValues[] = [
  {
    name: "space_saver",
    label: "Space saver",
    photoLongSidePixels: 2560,
    photoWebpQuality: 85,
    hdrPhotoJpegQuality: 85,
    videoHeightPixels: 1080,
    videoBitrate30fps: bitrate(6, 8),
    videoBitrate60fps: bitrate(6, 8),
  },
  {
    name: "balanced",
    label: "Balanced",
    photoLongSidePixels: 4000,
    photoWebpQuality: 90,
    hdrPhotoJpegQuality: 90,
    videoHeightPixels: 1440,
    videoBitrate30fps: bitrate(12),
    videoBitrate60fps: bitrate(18),
  },
  {
    name: "high_quality",
    label: "High quality",
    photoLongSidePixels: null,
    photoWebpQuality: 92,
    hdrPhotoJpegQuality: 92,
    videoHeightPixels: 2160,
    videoBitrate30fps: bitrate(25, 30),
    videoBitrate60fps: bitrate(25, 30),
  },
];
