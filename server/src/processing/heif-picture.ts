import { Type, type Static } from "typebox";
import type { GridLayout } from "./heif-filters.js";
import { maxInputPixels } from "./images.js";

const maxTiles = 1024;

const Stream = Type.Object({
  index: Type.Number(),
  id: Type.Optional(Type.String()),
  width: Type.Number(),
  height: Type.Number(),
  color_transfer: Type.Optional(Type.String()),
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

const hdrTransfers = new Set(["arib-std-b67", "smpte2084"]);

/** The picture of the primary item in what ffprobe reported, or an error when it can't be made out whole. */
export function pictureOfItem(
  probed: Probed,
  itemId: number,
): { layout: GridLayout; hdr: boolean } {
  const group = probed.stream_groups?.find((entry) => Number(entry.id) === itemId);
  if (group) {
    const grid = group.components?.[0];
    if (grid) assertPixelLimit(grid.width, grid.height);
    const tiles = grid?.subcomponents ?? [];
    if (group.type !== "Tile Grid" || !grid || tiles.length === 0 || tiles.length > maxTiles) {
      throw new Error("The tile grid can't be read");
    }
    const tileStreams = tiles.map((tile) =>
      group.streams?.find((s) => s.index === tile.stream_index),
    );
    const first = tileStreams[0];
    if (!first || tileStreams.some((s) => s?.width !== first.width || s.height !== first.height)) {
      throw new Error("The tiles differ in size");
    }
    const covered = tiles.length * first.width * first.height;
    const inside = tiles.every(
      (tile) =>
        tile.tile_horizontal_offset + first.width <= grid.coded_width &&
        tile.tile_vertical_offset + first.height <= grid.coded_height,
    );
    const distinct = new Set(
      tiles.map((t) => [t.tile_horizontal_offset, t.tile_vertical_offset].join("_")),
    );
    const fitsCrop =
      grid.horizontal_offset + grid.width <= grid.coded_width &&
      grid.vertical_offset + grid.height <= grid.coded_height;
    if (
      covered !== grid.coded_width * grid.coded_height ||
      !inside ||
      distinct.size !== tiles.length ||
      !fitsCrop
    ) {
      throw new Error("The tiles do not make up the picture");
    }
    return {
      layout: {
        width: grid.width,
        height: grid.height,
        left: grid.horizontal_offset,
        top: grid.vertical_offset,
        tiles,
      },
      hdr: hdrTransfers.has(first.color_transfer ?? ""),
    };
  }
  const single = probed.streams?.find(
    (stream) => stream.id !== undefined && Number(stream.id) === itemId,
  );
  if (!single) throw new Error("ffmpeg can't read the primary picture");
  assertPixelLimit(single.width, single.height);
  return {
    layout: {
      width: single.width,
      height: single.height,
      left: 0,
      top: 0,
      tiles: [{ stream_index: single.index, tile_horizontal_offset: 0, tile_vertical_offset: 0 }],
    },
    hdr: hdrTransfers.has(single.color_transfer ?? ""),
  };
}

function assertPixelLimit(width: number, height: number) {
  if (width * height > maxInputPixels) throw new Error("The picture has too many pixels");
}
