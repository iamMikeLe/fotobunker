import { execFile } from "node:child_process";
import { readFile } from "node:fs/promises";
import { join } from "node:path";
import { promisify } from "node:util";
import sharp from "sharp";
import { describe, expect, it } from "vitest";
import {
  buildHeif,
  clap,
  gridData,
  imir,
  irot,
  ispe,
  overlayData,
  type Item,
} from "./helpers/heif-builder.js";
import {
  cornerColours,
  cornerPixels,
  derive,
  tile,
  upright,
  useDataDirectory,
  type Corners,
} from "./helpers/heic.js";

const run = promisify(execFile);
const dataDirectory = useDataDirectory();

/** The parameter sets of decoder settings (`hvcC`), as length-prefixed units to put in front of the picture data. */
function parameterSets(hvcC: Buffer): Buffer {
  const units: Buffer[] = [];
  let at = 8 + 22;
  const arrays = hvcC.readUInt8(at);
  at += 1;
  for (let array = 0; array < arrays; array += 1) {
    at += 1;
    const count = hvcC.readUInt16BE(at);
    at += 2;
    for (let unit = 0; unit < count; unit += 1) {
      const size = hvcC.readUInt16BE(at);
      const header = Buffer.alloc(4);
      header.writeUInt32BE(size);
      units.push(header, hvcC.subarray(at + 2, at + 2 + size));
      at += 2 + size;
    }
  }
  return Buffer.concat(units);
}

const colours = ["red", "green", "blue", "yellow"];

/** A 256 px tile of one colour; hidden, as the tiles of a grid are. */
function tileItem(id: number, colour: string, props: Buffer[] = []): Item {
  const made = tile(colour);
  return {
    id,
    type: "hvc1",
    data: made.data,
    props: [ispe(256, 256), made.hvcC, made.colr, ...props],
    hidden: true,
  };
}

const tiles = (firstId = 1) => colours.map((colour, index) => tileItem(firstId + index, colour));

/** A grid item over the given tile ids; 2 x 2 tiles of 256 px unless said otherwise. */
function gridItem(
  id: number,
  tileIds: number[],
  props: Buffer[] = [],
  shape = [2, 2, 512, 512],
): Item {
  const [rows = 2, columns = 2, width = 512, height = 512] = shape;
  return {
    id,
    type: "grid",
    data: gridData(rows, columns, width, height),
    props: [ispe(width, height), ...props],
    refs: { dimg: tileIds },
  };
}

async function colourOf(items: Item[], primary: number, options = {}) {
  const { preview } = await derive(buildHeif({ items, primary, ...options }));
  return cornerColours(preview);
}

describe("the layout of a HEIC grid", { timeout: 60_000 }, () => {
  it("puts the tiles in the order the grid lists them, not the order they are stored in", async () => {
    const [red, green, blue, yellow] = tiles();
    const stored = [yellow, green, red, blue].filter((item): item is Item => item !== undefined);
    expect(await colourOf([...stored, gridItem(10, [1, 2, 3, 4])], 10)).toEqual(upright);
  });

  it("finds the primary grid when another grid or a thumbnail comes first", async () => {
    const decoy = colours.map((_, index) => tileItem(21 + index, "grey"));
    const items = [
      { ...tileItem(20, "grey"), refs: { thmb: [10] } },
      ...decoy,
      gridItem(25, [21, 22, 23, 24]),
      ...tiles(),
      gridItem(10, [1, 2, 3, 4]),
    ];
    expect(await colourOf(items, 10)).toEqual(upright);
  });

  it("makes the picture of a photo that is followed by a video with sound, as a motion photo is", async () => {
    const clip = join(dataDirectory(), "clip.mp4");
    await run("ffmpeg", [
      ...["-v", "error", "-f", "lavfi", "-i", "color=c=red:s=64x64:d=0.2:r=10"],
      ...["-f", "lavfi", "-i", "sine=d=0.2", "-c:v", "mpeg4", "-c:a", "aac", "-y", clip],
    ]);
    const items = [{ ...tileItem(1, "red"), hidden: false }];
    const { preview } = await derive(buildHeif({ items, primary: 1, tail: await readFile(clip) }));
    expect((await cornerColours(preview))[0]).toBe("red");
  });

  it("leaves the crop of a single picture to ffmpeg, which has made it already", async () => {
    const items = [{ ...tileItem(1, "red", [clap(100, 60, 0, 0)]), hidden: false }];
    const { preview } = await derive(buildHeif({ items, primary: 1 }));
    expect(await sharp(preview).metadata()).toMatchObject({ width: 100, height: 60 });
  });

  it("fails a single picture cropped after a turn, which ffmpeg's crop could not be told from", async () => {
    const items = [{ ...tileItem(1, "red", [irot(1), clap(100, 60, 0, 0)]), hidden: false }];
    await expect(derive(buildHeif({ items, primary: 1 }))).rejects.toThrow();
  });

  it("finds the primary picture among several single pictures", async () => {
    const items = [tileItem(1, "grey"), tileItem(2, "red"), tileItem(3, "blue")];
    const { preview } = await derive(buildHeif({ items, primary: 2 }));
    expect((await cornerColours(preview))[0]).toBe("red");
  });

  const turnedThenMirrored: [string, Buffer[], Corners][] = [
    ["a mirror then a turn", [imir(1), irot(1)], ["red", "blue", "green", "yellow"]],
    ["a turn then a mirror", [irot(1), imir(1)], ["yellow", "green", "blue", "red"]],
  ];
  it.each(turnedThenMirrored)(
    "applies the steps in the file's order: %s",
    async (_name, steps, corners) => {
      expect(await colourOf([...tiles(), gridItem(10, [1, 2, 3, 4], steps)], 10)).toEqual(corners);
    },
  );

  it("crops by the clean aperture, from the centre and its offset", async () => {
    // 256 x 512 around a centre 128 px left of the middle: the left half
    const items = [...tiles(), gridItem(10, [1, 2, 3, 4], [clap(256, 512, -128, 0)])];
    expect(await colourOf(items, 10)).toEqual(["red", "red", "blue", "blue"]);
  });

  it("reads property indexes of 16 bits", async () => {
    const items = [...tiles(), gridItem(10, [1, 2, 3, 4], [irot(2)])];
    expect(await colourOf(items, 10, { wideIndexes: true })).toEqual([
      "yellow",
      "blue",
      "green",
      "red",
    ]);
  });

  it("fails an overlay, even when its pieces cover the picture exactly", async () => {
    const overlay = (offsets: [number, number][], width: number, height: number): Item => ({
      id: 10,
      type: "iovl",
      data: overlayData(width, height, offsets),
      props: [ispe(width, height)],
      refs: { dimg: [1, 2, 3, 4] },
    });
    const whole: [number, number][] = [
      [0, 0],
      [256, 0],
      [0, 256],
      [256, 256],
    ];
    const gap: [number, number][] = [
      [0, 0],
      [128, 0],
      [512, 0],
      [768, 0],
    ];
    await expect(
      derive(buildHeif({ items: [...tiles(), overlay(whole, 512, 512)], primary: 10 })),
    ).rejects.toThrow();
    await expect(
      derive(buildHeif({ items: [...tiles(), overlay(gap, 1024, 256)], primary: 10 })),
    ).rejects.toThrow();
  });

  it("fails a grid that misses a tile or lists one too many", async () => {
    const bad = [
      [1, 2, 3],
      [1, 2, 3, 4, 1],
    ];
    for (const ids of bad) {
      const items = [...tiles(), gridItem(10, ids)];
      await expect(derive(buildHeif({ items, primary: 10 }))).rejects.toThrow();
    }
  });

  it("fails tiles that differ in size, and a tile whose stated size is not its size", async () => {
    const small = tile("blue", "128x256");
    const odd: Item = {
      ...tileItem(3, "blue"),
      data: small.data,
      props: [ispe(128, 256), small.hvcC],
    };
    await expect(
      derive(
        buildHeif({
          items: [
            tileItem(1, "red"),
            tileItem(2, "green"),
            odd,
            tileItem(4, "yellow"),
            gridItem(10, [1, 2, 3, 4]),
          ],
          primary: 10,
        }),
      ),
    ).rejects.toThrow();
    const lying: Item = { ...tileItem(3, "blue"), props: [ispe(128, 256), tile("blue").hvcC] };
    await expect(
      derive(
        buildHeif({
          items: [
            tileItem(1, "red"),
            tileItem(2, "green"),
            lying,
            tileItem(4, "yellow"),
            gridItem(10, [1, 2, 3, 4]),
          ],
          primary: 10,
        }),
      ),
    ).rejects.toThrow();
  });

  it("fails a grid whose tiles are larger than the picture needs", async () => {
    const many = Array.from({ length: 16 }, (_, index) => tileItem(index + 1, "red"));
    const ids = many.map((item) => item.id);
    await expect(
      derive(
        buildHeif({ items: [...many, gridItem(100, ids, [], [4, 4, 100, 100])], primary: 100 }),
      ),
    ).rejects.toThrow(/do not make up/);
  });

  it("fails a grid with a whole row or column of tiles the picture does not need", async () => {
    const wide = [...tiles(), gridItem(10, [1, 2, 3, 4], [], [1, 4, 100, 256])];
    await expect(derive(buildHeif({ items: wide, primary: 10 }))).rejects.toThrow(/do not make up/);
    const tall = [...tiles(), gridItem(10, [1, 2, 3, 4], [], [4, 1, 256, 100])];
    await expect(derive(buildHeif({ items: tall, primary: 10 }))).rejects.toThrow(/do not make up/);
  });

  it("fails a grid that states a picture larger than its tiles", async () => {
    const items = [...tiles(), gridItem(10, [1, 2, 3, 4], [], [2, 2, 600, 512])];
    await expect(derive(buildHeif({ items, primary: 10 }))).rejects.toThrow();
  });

  it("fails a single picture whose stated size is not the size of the picture", async () => {
    const red = tile("red");
    const items: Item[] = [
      { id: 1, type: "hvc1", data: red.data, props: [ispe(100, 100), red.hvcC] },
    ];
    await expect(derive(buildHeif({ items, primary: 1 }))).rejects.toThrow(/states/);
  });

  /** A tile item whose stated size and decoder settings say 256 x 256, but whose data carries its own 512 x 512. */
  function oversizedTile(id: number): Item {
    const big = tile("red", "512x512");
    const small = tile("red");
    return {
      id,
      type: "hvc1",
      data: Buffer.concat([parameterSets(big.hvcC), big.data]),
      props: [ispe(256, 256), small.hvcC],
      hidden: true,
    };
  }

  it("fails a single picture that decodes larger than the file says", async () => {
    await expect(
      derive(buildHeif({ items: [{ ...oversizedTile(1), hidden: false }], primary: 1 })),
    ).rejects.toThrow();
  });

  it("fails tiles that decode larger than the file says, rather than show a corner of each", async () => {
    const items = [1, 2, 3, 4].map(oversizedTile);
    await expect(
      derive(buildHeif({ items: [...items, gridItem(10, [1, 2, 3, 4])], primary: 10 })),
    ).rejects.toThrow();
  });

  it("uses the decoder settings of the file's header, not settings repeated inside the picture data", async () => {
    const big = tile("red", "512x512");
    const small = tile("red");
    // The data starts with settings for a 512 px picture, then holds a 256 px one
    const items: Item[] = [
      {
        id: 1,
        type: "hvc1",
        data: Buffer.concat([parameterSets(big.hvcC), small.data]),
        props: [ispe(256, 256), small.hvcC],
      },
    ];
    const { preview } = await derive(buildHeif({ items, primary: 1 }));
    const [corner] = await cornerPixels(preview);
    expect(corner?.[0]).toBeGreaterThan(150);
  });

  it("fails a file whose meta box is larger than the limit", async () => {
    const items = [...tiles(), gridItem(10, [1, 2, 3, 4])];
    await expect(
      derive(buildHeif({ items, primary: 10, padding: 17 * 1024 * 1024 })),
    ).rejects.toThrow(/too large/);
  });

  it("makes the same picture of a plain grid, so the failures above are the layout's doing", async () => {
    expect(await colourOf([...tiles(), gridItem(10, [1, 2, 3, 4])], 10)).toEqual(upright);
  });
});
