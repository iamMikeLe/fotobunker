import type { Colour, Transform } from "./heif-layout.js";
import { toneMapFilter } from "./video.js";

export interface GridLayout {
  /** True for a grid, whose picture is cut out of the top left of the stacked tiles. */
  isGrid: boolean;
  width: number;
  height: number;
  /** `index` is the stream's index in the file. */
  tiles: { index: number; x: number; y: number }[];
}

/** The HDR colours ffprobe reads from the picture data, named as ffmpeg's `setparams` names them. */
export interface HdrColours {
  transfer: string;
  primaries: string | undefined;
  matrix: string | undefined;
  range: string | undefined;
}

export interface FilterGraph {
  graph: string;
  /** True when the colours were tone mapped to SDR: a profile of the file no longer describes them. */
  toneMapped: boolean;
  /** The size the picture has at the end, before shrinking. */
  width: number;
  height: number;
}

interface FilterOptions {
  longSide: number;
  hdr: HdrColours | undefined;
  colour: Colour;
}

const primaryNames = new Map([
  [1, "bt709"],
  [5, "bt470bg"],
  [6, "smpte170m"],
  [9, "bt2020"],
  [11, "smpte431"],
  [12, "smpte432"],
]);
const transferNames = new Map([
  [1, "bt709"],
  [6, "smpte170m"],
  [13, "srgb"],
  [16, "smpte2084"],
  [18, "arib-std-b67"],
]);
const matrixNames = new Map([
  [1, "bt709"],
  [5, "bt470bg"],
  [6, "smpte170m"],
  [9, "bt2020nc"],
  [10, "bt2020c"],
]);
/** The colour filters work on whole pairs of pixels (the colour is half the size). */
const evenSize = "crop=trunc(iw/2)*2:trunc(ih/2)*2:0:0";
const hdrTransfers = new Set([16, 18]);
/** BT.2020, DCI P3 and Display P3. */
const wideGamut = new Set([9, 11, 12]);

/**
 * The ffmpeg filter graph that stacks the tiles, cuts the picture out of them, applies the orientation once,
 * shrinks it to `longSide` (never enlarges) and, for HDR, tone maps it to SDR. Its output is labelled `picture`.
 * Without a crop in the file's steps, the picture is shrunk first, so that turning and mirroring work on
 * the small picture.
 */
export function heifFilterChain(
  layout: GridLayout,
  steps: Transform[],
  options: FilterOptions,
): FilterGraph {
  const inputs = layout.tiles.map((tile) => `[0:${String(tile.index)}]`).join("");
  const positions = layout.tiles.map((tile) => [tile.x, tile.y].join("_")).join("|");
  const stack =
    layout.tiles.length === 1
      ? `${inputs}null`
      : `${inputs}xstack=inputs=${String(layout.tiles.length)}:layout=${positions}`;
  // ffmpeg has already cropped a single picture by its clean aperture
  const {
    transforms,
    width: startWidth,
    height: startHeight,
  } = layout.isGrid
    ? { transforms: steps, width: layout.width, height: layout.height }
    : withoutLeadingCrops(steps, layout);
  const shrink = `scale='min(${String(options.longSide)},iw)':'min(${String(options.longSide)},ih)':force_original_aspect_ratio=decrease:flags=lanczos`;
  const colours = colourFilters(options);
  const hasCrop = transforms.some((transform) => transform.kind === "crop");
  const oriented = orientation(transforms, startWidth, startHeight);
  const filters = [
    stack,
    ...(layout.isGrid ? [cropFilter(layout.width, layout.height, 0, 0)] : []),
    ...(hasCrop ? [...oriented.filters, shrink] : [shrink, ...oriented.filters]),
    ...colours.filters,
  ];
  return {
    graph: `${filters.join(",")}[picture]`,
    toneMapped: colours.toneMapped,
    width: oriented.width,
    height: oriented.height,
  };
}

/** The crops at the start are done by ffmpeg; one after a turn or mirror could not be told apart, so it fails. */
function withoutLeadingCrops(steps: Transform[], layout: GridLayout) {
  let [width, height] = [layout.width, layout.height];
  let cut = 0;
  for (const step of steps) {
    if (step.kind !== "crop") break;
    [width, height] = [Math.round(step.width), Math.round(step.height)];
    cut += 1;
  }
  const transforms = steps.slice(cut);
  if (transforms.some((step) => step.kind === "crop")) {
    throw new Error("A crop after a turn or mirror is not supported");
  }
  return { transforms, width, height };
}

/**
 * What makes the colours right. HDR is tone mapped to SDR (ffmpeg doesn't read an `nclx` box of a grid, so the
 * frames are tagged from it first), and wide gamut colours named by `nclx` are converted to sRGB. A profile the
 * file carries is attached to the picture afterwards instead and decides.
 */
function colourFilters({ hdr, colour }: FilterOptions): { filters: string[]; toneMapped: boolean } {
  const nclx = colour.nclx;
  const toneMapped = (filters: string[]) => ({ filters, toneMapped: true });
  if (!nclx) {
    if (!hdr) return { filters: [], toneMapped: false };
    // A grid's frames carry no colour tags: give them what ffprobe read from the picture data
    const tags = [
      `color_primaries=${hdr.primaries ?? "bt2020"}`,
      `color_trc=${hdr.transfer}`,
      // HDR that doesn't name its matrix is BT.2020 non-constant luminance, limited range
      `colorspace=${hdr.matrix ?? "bt2020nc"}`,
      `range=${hdr.range ?? "tv"}`,
    ].filter((tag) => typeof tag === "string");
    return toneMapped([evenSize, `setparams=${tags.join(":")}`, toneMapFilter]);
  }
  const primaries = primaryNames.get(nclx.primaries);
  const transfer = transferNames.get(nclx.transfer);
  const matrix = matrixNames.get(nclx.matrix);
  const range = nclx.fullRange ? "pc" : "tv";
  if (hdr || hdrTransfers.has(nclx.transfer)) {
    const tags = [
      // HDR that doesn't name its primaries is BT.2020
      `color_primaries=${primaries ?? "bt2020"}`,
      transfer && `color_trc=${transfer}`,
      matrix && `colorspace=${matrix}`,
      `range=${range}`,
    ].filter((tag) => typeof tag === "string");
    return toneMapped([evenSize, `setparams=${tags.join(":")}`, toneMapFilter]);
  }
  if (colour.profile || !wideGamut.has(nclx.primaries)) return { filters: [], toneMapped: false };
  if (!primaries || !transfer || !matrix) throw new Error("The colours are not supported");
  return {
    toneMapped: false,
    filters: [
      evenSize,
      `colorspace=ispace=${matrix}:iprimaries=${primaries}:itrc=${transfer}:irange=${range}:space=bt709:primaries=bt709:trc=srgb:range=pc`,
    ],
  };
}

/**
 * Counter-clockwise quarter turns, mirrors (axis 0 flips top to bottom, as libheif and ffmpeg read it) and
 * crops, in the file's order. A crop that does not fit the picture at that step is an error.
 */
function orientation(transforms: Transform[], startWidth: number, startHeight: number) {
  let [width, height] = [startWidth, startHeight];
  const filters = transforms.flatMap((transform) => {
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
  return { filters, width, height };
}

/** `exact` lets the picture have an odd size although the pixel format is subsampled. */
function cropFilter(width: number, height: number, left: number, top: number): string {
  return `crop=${[width, height, left, top].join(":")}:exact=1`;
}
