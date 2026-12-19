import { describe, expect, it } from "vitest";
import type { HeifLayout } from "./heif-layout.js";
import { pictureOfItem } from "./heif-picture.js";

type Probed = Parameters<typeof pictureOfItem>[0];

/** What ffprobe reports for a grid of `rows` x `columns` tiles whose item ids are 1, 2, 3... */
function gridProbe(shape: {
  rows: number;
  columns: number;
  tile: number[];
  width: number;
  height: number;
}): Probed {
  const [tileWidth = 0, tileHeight = 0] = shape.tile;
  const count = shape.rows * shape.columns;
  const streams = Array.from({ length: count }, (_, position) => ({
    index: 10 + position,
    id: `0x${(position + 1).toString(16)}`,
    width: tileWidth,
    height: tileHeight,
  }));
  return {
    streams,
    stream_groups: [
      {
        id: "0x64",
        type: "Tile Grid",
        streams,
        components: [
          {
            coded_width: shape.columns * tileWidth,
            coded_height: shape.rows * tileHeight,
            horizontal_offset: 0,
            vertical_offset: 0,
            width: shape.width,
            height: shape.height,
            subcomponents: streams.map((_, position) => ({
              stream_index: position,
              tile_horizontal_offset: (position % shape.columns) * tileWidth,
              tile_vertical_offset: Math.floor(position / shape.columns) * tileHeight,
            })),
          },
        ],
      },
    ],
  };
}

function layoutOf(
  primaryType: string,
  count: number,
  tile: [number, number],
  picture: [number, number],
): HeifLayout {
  const sizes = new Map([[100, { width: picture[0], height: picture[1] }]]);
  const tileIds = Array.from({ length: count }, (_, position) => position + 1);
  for (const id of tileIds) sizes.set(id, { width: tile[0], height: tile[1] });
  return { primaryId: 100, primaryType, tileIds, sizes, transforms: [], colour: {} };
}

describe("the primary picture of a file", () => {
  it("takes the tiles by their place in the group and their stream's index in the file", () => {
    const shape = { rows: 2, columns: 2, tile: [512, 512], width: 1000, height: 1000 };
    const picture = pictureOfItem(gridProbe(shape), layoutOf("grid", 4, [512, 512], [1000, 1000]));
    expect(picture.layout.tiles).toEqual([
      { index: 10, x: 0, y: 0 },
      { index: 11, x: 512, y: 0 },
      { index: 12, x: 0, y: 512 },
      { index: 13, x: 512, y: 512 },
    ]);
  });

  it("refuses a grid of more pixels than the limit, and tiles that add up to more", () => {
    const wide = { rows: 2, columns: 2, tile: [6600, 4950], width: 13200, height: 9900 };
    expect(() =>
      pictureOfItem(gridProbe(wide), layoutOf("grid", 4, [6600, 4950], [13200, 9900])),
    ).toThrow(/too many pixels/);
    // The picture is within the limit (118.8 MP) but the tiles are 130.7 MP
    const tilesOver = { rows: 2, columns: 2, tile: [6600, 4950], width: 12000, height: 9900 };
    expect(() =>
      pictureOfItem(gridProbe(tilesOver), layoutOf("grid", 4, [6600, 4950], [12000, 9900])),
    ).toThrow(/too many pixels/);
  });

  it("refuses a single picture of more pixels than the limit, and one whose size differs from the stated one", () => {
    const single = (width: number, height: number): Probed => ({
      streams: [{ index: 0, id: "0x64", width, height }],
    });
    expect(() =>
      pictureOfItem(single(12000, 10001), layoutOf("hvc1", 0, [0, 0], [12000, 10001])),
    ).toThrow(/too many pixels/);
    expect(() =>
      pictureOfItem(single(12000, 9000), layoutOf("hvc1", 0, [0, 0], [100, 100])),
    ).toThrow(/states/);
    expect(
      pictureOfItem(single(12000, 10000), layoutOf("hvc1", 0, [0, 0], [12000, 10000])).layout.width,
    ).toBe(12000);
  });

  it("takes the group and the stream of the primary item, not the first one", () => {
    const other = gridProbe({ rows: 1, columns: 1, tile: [256, 256], width: 256, height: 256 });
    const group = other.stream_groups?.[0];
    const probed: Probed = {
      streams: [
        { index: 0, id: "0x1", width: 256, height: 256 },
        { index: 1, id: "0x64", width: 300, height: 200 },
      ],
      stream_groups: group ? [{ ...group, id: "0x65" }] : [],
    };
    const picture = pictureOfItem(probed, layoutOf("hvc1", 0, [0, 0], [300, 200]));
    expect(picture.layout.tiles[0]?.index).toBe(1);
    expect(() => pictureOfItem(probed, layoutOf("grid", 1, [256, 256], [256, 256]))).toThrow();
  });

  it("refuses a stream that is not a picture", () => {
    const probed: Probed = { streams: [{ index: 0, id: "0x64" }] };
    expect(() => pictureOfItem(probed, layoutOf("hvc1", 0, [0, 0], [10, 10]))).toThrow();
  });
});
