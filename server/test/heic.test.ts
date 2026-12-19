import { execFile } from "node:child_process";
import { readdir, readFile, writeFile } from "node:fs/promises";
import { join } from "node:path";
import { promisify } from "node:util";
import sharp from "sharp";
import { describe, expect, it } from "vitest";
import {
  cornerColours,
  derive,
  readFixture,
  upright,
  useDataDirectory,
  type Corners,
} from "./helpers/heic.js";

const run = promisify(execFile);
const dataDirectory = useDataDirectory();

/** Rotation (counter-clockwise quarter turns) or mirror axis, written into the fixture's `irot` box. */
function oriented(file: Buffer, change: { turns: number } | { mirrorAxis: number }): Buffer {
  const copy = Buffer.from(file);
  const at = copy.indexOf("irot");
  if (at < 0) throw new Error("The fixture has no irot box");
  if ("turns" in change) {
    copy.writeUInt8(change.turns, at + 4);
  } else {
    copy.write("imir", at, "latin1");
    copy.writeUInt8(change.mirrorAxis, at + 4);
  }
  return copy;
}

describe("HEIC thumbnails", { timeout: 60_000 }, () => {
  it("puts a grid of tiles together whole, with a last tile that is not full", async () => {
    const { thumbnail, preview } = await derive(await readFixture("quadrants-grid.heic"));
    expect(await sharp(preview).metadata()).toMatchObject({
      format: "webp",
      width: 1101,
      height: 517,
    });
    expect(await sharp(thumbnail).metadata()).toMatchObject({ width: 400, height: 188 });
    expect(await cornerColours(preview)).toEqual(upright);
    expect(await cornerColours(thumbnail)).toEqual(upright);
  });

  it("decodes a photo that is a single picture", async () => {
    const { preview } = await derive(await readFixture("quadrants-single.heic"));
    expect(await sharp(preview).metadata()).toMatchObject({ width: 302, height: 202 });
    expect(await cornerColours(preview)).toEqual(upright);
  });

  it("decodes an AVIF photo", async () => {
    const { preview } = await derive(await readFixture("quadrants.avif"));
    expect(await sharp(preview).metadata()).toMatchObject({ width: 302, height: 202 });
    expect(await cornerColours(preview)).toEqual(upright);
  });

  it("makes a picture of a single photo that a clean aperture crops, as ffmpeg crops it", async () => {
    // 301 x 201 pixels of a 302 x 202 picture; ffmpeg's frame is one pixel smaller each way
    const { preview } = await derive(await readFixture("quadrants-odd.heic"));
    const { width, height } = await sharp(preview).metadata();
    expect([width, height]).toEqual([300, 200]);
    expect(await cornerColours(preview)).toEqual(upright);
  });

  const rotations: [number, Corners][] = [
    [1, ["green", "yellow", "red", "blue"]],
    [2, ["yellow", "blue", "green", "red"]],
    [3, ["blue", "red", "yellow", "green"]],
  ];
  it.each(rotations)("turns a grid the right way up once for irot %i", async (turns, corners) => {
    const grid = await readFixture("quadrants-grid.heic");
    const { preview } = await derive(oriented(grid, { turns }));
    const size = await sharp(preview).metadata();
    expect(turns === 2 ? [size.width, size.height] : [size.height, size.width]).toEqual([
      1101, 517,
    ]);
    expect(await cornerColours(preview)).toEqual(corners);
  });

  it.each([
    [0, ["blue", "yellow", "red", "green"]],
    [1, ["green", "red", "yellow", "blue"]],
  ] as [number, Corners][])("mirrors a grid for imir axis %i", async (mirrorAxis, corners) => {
    const grid = await readFixture("quadrants-grid.heic");
    const { preview } = await derive(oriented(grid, { mirrorAxis }));
    expect(await cornerColours(preview)).toEqual(corners);
  });

  it("orients a single picture as ffmpeg's own reading does", async () => {
    const single = await readFixture("quadrants-single.heic");
    const changes = [{ turns: 1 }, { turns: 3 }, { mirrorAxis: 0 }, { mirrorAxis: 1 }];
    for (const change of changes) {
      const bytes = oriented(single, change);
      const reference = join(dataDirectory(), "reference.png");
      await writeFile(join(dataDirectory(), "reference.heic"), bytes);
      await run("ffmpeg", [
        "-v",
        "error",
        "-y",
        "-i",
        join(dataDirectory(), "reference.heic"),
        "-frames:v",
        "1",
        reference,
      ]);
      const { preview } = await derive(bytes);
      expect(await cornerColours(preview)).toEqual(await cornerColours(await readFile(reference)));
    }
  });

  it("tone maps a picture of an HDR transfer function, which changes its pixels", async () => {
    const grid = await readFixture("quadrants-grid.heic");
    const hdr = Buffer.from(grid);
    hdr.writeUInt16BE(16, hdr.indexOf("nclx") + 6); // PQ
    const plain = await derive(grid);
    const mapped = await derive(hdr);
    expect(await sharp(mapped.preview).metadata()).toMatchObject({ width: 1100, height: 516 });
    expect(mapped.preview.equals(plain.preview)).toBe(false);
  });

  it("fails a damaged tile, a truncated file and a file that is not an image, leaving no temporary files", async () => {
    const grid = await readFixture("quadrants-grid.heic");
    const damaged = Buffer.from(grid);
    for (let at = grid.length - 600; at < grid.length - 400; at += 1) damaged.writeUInt8(0xa5, at);
    const bad = [
      damaged,
      grid.subarray(0, grid.length - 700),
      grid.subarray(0, 200),
      Buffer.from("ftypheic".padEnd(64, "x")),
    ];
    for (const bytes of bad) await expect(derive(bytes)).rejects.toThrow();
    expect(await readdir(join(dataDirectory(), "tmp")).catch(() => [])).toEqual([]);
    await expect(readdir(join(dataDirectory(), "cache/m1"))).rejects.toThrow();
  });

  it("fails a cropped picture instead of showing it wrongly", async () => {
    const cropped = Buffer.from(await readFixture("quadrants-grid.heic"));
    cropped.write("clap", cropped.indexOf("irot"), "latin1");
    await expect(derive(cropped)).rejects.toThrow(/crop/i);
  });

  it("fails a picture with more pixels than the limit before decoding it", async () => {
    const huge = Buffer.from(await readFixture("quadrants-grid.heic"));
    const gridData = huge.indexOf(Buffer.from("00000102044d0205", "hex"));
    expect(gridData).toBeGreaterThan(0);
    huge.writeUInt16BE(20_000, gridData + 4);
    huge.writeUInt16BE(20_000, gridData + 6);
    await expect(derive(huge)).rejects.toThrow(/too many pixels/);
  });
});
