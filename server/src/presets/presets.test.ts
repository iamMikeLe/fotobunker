import { describe, expect, it } from "vitest";
import { defaultPresetName, presets } from "./presets.js";

describe("presets", () => {
  it("match the table in docs/decisions.md", () => {
    expect(presets).toEqual([
      {
        name: "space_saver",
        label: "Space saver",
        photoLongSidePixels: 2560,
        photoWebpQuality: 85,
        hdrPhotoJpegQuality: 85,
        videoHeightPixels: 1080,
        videoBitrate30fps: { minMegabitsPerSecond: 6, maxMegabitsPerSecond: 8 },
        videoBitrate60fps: { minMegabitsPerSecond: 6, maxMegabitsPerSecond: 8 },
      },
      {
        name: "balanced",
        label: "Balanced",
        photoLongSidePixels: 4000,
        photoWebpQuality: 90,
        hdrPhotoJpegQuality: 90,
        videoHeightPixels: 1440,
        videoBitrate30fps: { minMegabitsPerSecond: 12, maxMegabitsPerSecond: 12 },
        videoBitrate60fps: { minMegabitsPerSecond: 18, maxMegabitsPerSecond: 18 },
      },
      {
        name: "high_quality",
        label: "High quality",
        photoLongSidePixels: null,
        photoWebpQuality: 92,
        hdrPhotoJpegQuality: 92,
        videoHeightPixels: 2160,
        videoBitrate30fps: { minMegabitsPerSecond: 25, maxMegabitsPerSecond: 30 },
        videoBitrate60fps: { minMegabitsPerSecond: 25, maxMegabitsPerSecond: 30 },
      },
    ]);
  });

  it("make Balanced the default", () => {
    expect(defaultPresetName).toBe("balanced");
  });
});
