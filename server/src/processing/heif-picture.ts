import { Type, type Static } from "typebox";
import type { GridLayout, HdrColours } from "./heif-filters.js";
import { maxTiles, type HeifLayout } from "./heif-layout.js";

/** The most pixels of a HEIC or AVIF picture (and of all its tiles together): all tiles are decoded at once. */
export const maxHeifPixels = 120_000_000;

const Stream = Type.Object({
  index: Type.Number(),
  id: Type.Optional(Type.String()),
  // Streams that are not pictures (the video of a motion photo) have no size
  width: Type.Optional(Type.Number()),
  height: Type.Optional(Type.Number()),
  color_transfer: Type.Optional(Type.String()),
  color_primaries: Type.Optional(Type.String()),
  color_space: Type.Optional(Type.String()),
  color_range: Type.Optional(Type.String()),
  codec_name: Type.Optional(Type.String()),
});
export const Probe = Type.Object({
  streams: Type.Optional(Type.Array(Stream)),
  stream_groups: Type.Optional(
    Type.Array(
      Type.Object({
        id: Type.Optional(Type.String()),
        type: Type.String(),
        components: Type.Optional(
          Type.Array(
            Type.Object({
              coded_width: Type.Number(),
              coded_height: Type.Number(),
              horizontal_offset: Type.Number(),
              vertical_offset: Type.Number(),
              width: Type.Number(),
              height: Type.Number(),
              subcomponents: Type.Array(
                Type.Object({
                  stream_index: Type.Number(),
                  tile_horizontal_offset: Type.Number(),
                  tile_vertical_offset: Type.Number(),
                }),
              ),
            }),
          ),
        ),
        streams: Type.Optional(Type.Array(Stream)),
      }),
    ),
  ),
});
type Probed = Static<typeof Probe>;
type ProbedStream = Static<typeof Stream>;

export interface Picture {
  layout: GridLayout;
  /** The HDR colours ffprobe reports for the tiles, or nothing for an SDR picture. */
  hdr: HdrColours | undefined;
  /** The size of one decoded frame as the file states it: ffmpeg refuses a larger one. */
  frameWidth: number;
  frameHeight: number;
  /** The codec of the tiles (or of the single picture), as ffprobe names it: `hevc`, `av1`... */
  codec: string;
}

const hdrTransfers = new Set(["arib-std-b67", "smpte2084"]);

function hdrOf(stream: ProbedStream): HdrColours | undefined {
  const transfer = stream.color_transfer ?? "";
  if (!hdrTransfers.has(transfer)) return undefined;
  const known = (value: string | undefined) => (value && value !== "unknown" ? value : undefined);
  return {
    transfer,
    primaries: known(stream.color_primaries),
    matrix: known(stream.color_space),
    range: known(stream.color_range),
  };
}
const singleTypes = new Set(["hvc1", "hev1", "av01"]);

/**
 * The primary picture of a file, from what ffprobe reported and what the file's own boxes say. Both must
 * agree, the size must be within the limit (for the picture and for all tiles added up), and a grid must be
 * exactly its tiles, each in its place. Throws otherwise: a picture made wrongly is worse than none.
 */
export function pictureOfItem(probed: Probed, layout: HeifLayout): Picture {
  return layout.primaryType === "grid"
    ? gridPicture(probed, layout)
    : singlePicture(probed, layout);
}

function gridPicture(probed: Probed, layout: HeifLayout): Picture {
  const group = probed.stream_groups?.find(
    (entry) => entry.type === "Tile Grid" && Number(entry.id) === layout.primaryId,
  );
  const grid = group?.components?.[0];
  if (!group || !grid) throw new Error("The tile grid can't be read");
  const tiles = grid.subcomponents;
  assertWithinLimit(grid.width * grid.height);
  if (tiles.length === 0 || tiles.length > maxTiles || tiles.length !== layout.tileIds.length) {
    throw new Error("The tile grid can't be read");
  }
  // A tile is named by its position in the group's own list, and its stream by that stream's file index
  const streams = tiles.map((tile) => group.streams?.[tile.stream_index]);
  const first = streams[0];
  if (!first?.width || !first.height) throw new Error("The tile grid can't be read");
  const [tileWidth, tileHeight] = [first.width, first.height];
  if (streams.some((stream) => stream?.codec_name !== first.codec_name)) {
    throw new Error("The tiles are not all of one kind");
  }
  const columns = Math.round(grid.coded_width / tileWidth);
  const rows = Math.round(grid.coded_height / tileHeight);
  const tileSizeMatches = (stream: ProbedStream | undefined, itemId: number | undefined) => {
    const stated = itemId === undefined ? undefined : layout.sizes.get(itemId);
    return (
      stream?.width === tileWidth &&
      stream.height === tileHeight &&
      stated?.width === tileWidth &&
      stated.height === tileHeight
    );
  };
  const inPlace = tiles.every((tile, position) => {
    const stream = streams[position];
    return (
      Number(stream?.id) === layout.tileIds[position] &&
      tileSizeMatches(stream, layout.tileIds[position]) &&
      tile.tile_horizontal_offset === (position % columns) * tileWidth &&
      tile.tile_vertical_offset === Math.floor(position / columns) * tileHeight
    );
  });
  if (
    !inPlace ||
    columns * rows !== tiles.length ||
    columns * tileWidth !== grid.coded_width ||
    rows * tileHeight !== grid.coded_height ||
    // no more tiles than the picture needs
    (columns - 1) * tileWidth >= grid.width ||
    (rows - 1) * tileHeight >= grid.height ||
    grid.horizontal_offset !== 0 ||
    grid.vertical_offset !== 0 ||
    grid.width > grid.coded_width ||
    grid.height > grid.coded_height
  ) {
    throw new Error("The tiles do not make up the picture");
  }
  assertWithinLimit(grid.coded_width * grid.coded_height);
  const stated = layout.sizes.get(layout.primaryId);
  if (stated && (stated.width !== grid.width || stated.height !== grid.height)) {
    throw new Error("The grid's size differs from the size it states");
  }
  return {
    layout: {
      isGrid: true,
      width: grid.width,
      height: grid.height,
      tiles: tiles.map((tile, position) => ({
        index: streams[position]?.index ?? -1,
        x: tile.tile_horizontal_offset,
        y: tile.tile_vertical_offset,
      })),
    },
    hdr: hdrOf(first),
    frameWidth: tileWidth,
    frameHeight: tileHeight,
    codec: first.codec_name ?? "",
  };
}

function singlePicture(probed: Probed, layout: HeifLayout): Picture {
  if (!singleTypes.has(layout.primaryType)) throw new Error("The primary item is not a picture");
  const single = probed.streams?.find((stream) => Number(stream.id) === layout.primaryId);
  const stated = layout.sizes.get(layout.primaryId);
  if (!single?.width || !single.height || !stated) throw new Error("ffmpeg can't read the picture");
  // ffprobe reads the size from the coded picture: it must be the size the file states
  if (single.width !== stated.width || single.height !== stated.height) {
    throw new Error("The picture's size differs from the size it states");
  }
  assertWithinLimit(single.width * single.height);
  return {
    layout: {
      isGrid: false,
      width: single.width,
      height: single.height,
      tiles: [{ index: single.index, x: 0, y: 0 }],
    },
    hdr: hdrOf(single),
    frameWidth: single.width,
    frameHeight: single.height,
    codec: single.codec_name ?? "",
  };
}

function assertWithinLimit(pixels: number) {
  if (pixels > maxHeifPixels) throw new Error("The picture has too many pixels");
}
