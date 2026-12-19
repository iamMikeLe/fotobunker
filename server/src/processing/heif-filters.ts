import { toneMapFilter } from "./video.js";
import type { Transform } from "./heif-layout.js";

export interface GridLayout {
  /** The size of the picture, and where it starts inside the stacked tiles. */
  width: number;
  height: number;
  left: number;
  top: number;
  tiles: { stream_index: number; tile_horizontal_offset: number; tile_vertical_offset: number }[];
}

/**
 * The ffmpeg filter graph that stacks the tiles, cuts the picture out of them, applies the orientation once,
 * shrinks it to `longSide` (never enlarges) and, for HDR, tone maps it to SDR. Its output is labelled `picture`.
 */
export function heifFilterChain(
  layout: GridLayout,
  transforms: Transform[],
  longSide: number,
  hdr: boolean,
): string {
  const inputs = layout.tiles.map((tile) => `[0:${String(tile.stream_index)}]`).join("");
  const positions = layout.tiles
    .map((tile) => [tile.tile_horizontal_offset, tile.tile_vertical_offset].join("_"))
    .join("|");
  const stack =
    layout.tiles.length === 1
      ? `${inputs}null`
      : `${inputs}xstack=inputs=${String(layout.tiles.length)}:layout=${positions}`;
  const steps = [
    stack,
    cropFilter(layout.width, layout.height, layout.left, layout.top),
    ...orientationFilters(transforms, layout.width, layout.height),
    `scale='min(${String(longSide)},iw)':'min(${String(longSide)},ih)':force_original_aspect_ratio=decrease:flags=lanczos`,
    ...(hdr ? [toneMapFilter] : []),
  ];
  return `${steps.join(",")}[picture]`;
}

/**
 * Counter-clockwise quarter turns, mirrors (axis 0 flips top to bottom, as libheif and ffmpeg read it) and
 * crops, in the file's order. A crop that does not fit the picture at that step is an error.
 */
function orientationFilters(transforms: Transform[], startWidth: number, startHeight: number) {
  let [width, height] = [startWidth, startHeight];
  return transforms.flatMap((transform) => {
    if (transform.kind === "mirror") return [transform.axis === 0 ? "vflip" : "hflip"];
    if (transform.kind === "crop") {
      const left = Math.round((width - transform.width) / 2 + transform.centreOffsetX);
      const top = Math.round((height - transform.height) / 2 + transform.centreOffsetY);
      const [keptWidth, keptHeight] = [Math.round(transform.width), Math.round(transform.height)];
      if (
        keptWidth < 1 ||
        keptHeight < 1 ||
        left < 0 ||
        top < 0 ||
        left + keptWidth > width ||
        top + keptHeight > height
      ) {
        throw new Error("The crop does not fit the picture");
      }
      [width, height] = [keptWidth, keptHeight];
      return [cropFilter(keptWidth, keptHeight, left, top)];
    }
    const turns = transform.quarterTurnsCounterClockwise;
    if (turns !== 2) [width, height] = [height, width];
    if (turns === 1) return ["transpose=2"];
    return turns === 2 ? ["hflip", "vflip"] : ["transpose=1"];
  });
}

/** `exact` lets the picture have an odd size although the pixel format is subsampled. */
function cropFilter(width: number, height: number, left: number, top: number): string {
  return `crop=${[width, height, left, top].join(":")}:exact=1`;
}
