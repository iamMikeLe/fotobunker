import { execFile } from "node:child_process";
import { mkdtemp, mkdir, readdir, readFile, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { promisify } from "node:util";
import sharp from "sharp";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { createMediaHandlers } from "../src/processing/media-jobs.js";
import { createLocalDiskStorage } from "../src/storage/local-disk.js";

const run = promisify(execFile);
const fixtures = join(dirname(fileURLToPath(import.meta.url)), "fixtures");

// The fixtures are four coloured quadrants: red top left, green top right, blue bottom left,
// yellow bottom right. See fixtures/README.md for how they were made.
const upright = ["red", "green", "blue", "yellow"] as const;
type Corners = readonly [string, string, string, string];

let dataDirectory: string;

beforeEach(async () => {
  dataDirectory = await mkdtemp(join(tmpdir(), "fotobunker-heic-"));
});

afterEach(async () => {
  await rm(dataDirectory, { recursive: true, force: true });
});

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

async function derive(bytes: Buffer) {
  await mkdir(join(dataDirectory, "library"), { recursive: true });
  await writeFile(join(dataDirectory, "library/photo.heic"), bytes);
  const handlers = createMediaHandlers(
    createLocalDiskStorage(dataDirectory),
    join(dataDirectory, "tmp"),
  );
  await handlers["photo-derivatives"]?.(
    {
      id: "job",
      type: "photo-derivatives",
      payload: { mediaId: "m1", sourceKey: "library/photo.heic" },
      status: "running",
      attempts: 1,
      runAfter: new Date(),
      error: null,
    },
    new AbortController().signal,
  );
  return {
    thumbnail: await readFile(join(dataDirectory, "cache/m1/thumb.webp")),
    preview: await readFile(join(dataDirectory, "cache/m1/preview.webp")),
  };
}

function nameOf(red: number, green: number, blue: number): string {
  if (red > 200 && green < 80 && blue < 80) return "red";
  if (green > 200 && red < 80 && blue < 80) return "green";
  if (blue > 200 && red < 80 && green < 80) return "blue";
  if (red > 200 && green > 200 && blue < 80) return "yellow";
  return `other(${[red, green, blue].join(",")})`;
}

/** The colour names a quarter of the way in from each corner: top left, top right, bottom left, bottom right. */
async function cornerColours(image: Buffer): Promise<Corners> {
  const { data, info } = await sharp(image)
    .removeAlpha()
    .raw()
    .toBuffer({ resolveWithObject: true });
  const at = (x: number, y: number) => {
    const offset = (Math.floor(y) * info.width + Math.floor(x)) * 3;
    return nameOf(data.readUInt8(offset), data.readUInt8(offset + 1), data.readUInt8(offset + 2));
  };
  const [w, h] = [info.width, info.height];
  return [
    at(w / 4, h / 4),
    at((3 * w) / 4, h / 4),
    at(w / 4, (3 * h) / 4),
    at((3 * w) / 4, (3 * h) / 4),
  ];
}

describe("HEIC thumbnails", { timeout: 60_000 }, () => {
  it("puts a grid of tiles together whole, with a last tile that is not full", async () => {
    const { thumbnail, preview } = await derive(
      await readFile(join(fixtures, "quadrants-grid.heic")),
    );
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
    const { preview } = await derive(await readFile(join(fixtures, "quadrants-single.heic")));
    expect(await sharp(preview).metadata()).toMatchObject({ width: 302, height: 202 });
    expect(await cornerColours(preview)).toEqual(upright);
  });

  it("decodes an AVIF photo", async () => {
    const { preview } = await derive(await readFile(join(fixtures, "quadrants.avif")));
    expect(await sharp(preview).metadata()).toMatchObject({ width: 302, height: 202 });
    expect(await cornerColours(preview)).toEqual(upright);
  });

  it("fails a single picture whose crop does not fit what ffmpeg decodes, rather than guess", async () => {
    // 301 x 201 pixels: the file crops 302 x 202 with a clean aperture, ffmpeg's frame is 300 x 200.
    await expect(derive(await readFile(join(fixtures, "quadrants-odd.heic")))).rejects.toThrow();
  });

  const rotations: [number, Corners][] = [
    [1, ["green", "yellow", "red", "blue"]],
    [2, ["yellow", "blue", "green", "red"]],
    [3, ["blue", "red", "yellow", "green"]],
  ];
  it.each(rotations)("turns a grid the right way up once for irot %i", async (turns, corners) => {
    const grid = await readFile(join(fixtures, "quadrants-grid.heic"));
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
    const grid = await readFile(join(fixtures, "quadrants-grid.heic"));
    const { preview } = await derive(oriented(grid, { mirrorAxis }));
    expect(await cornerColours(preview)).toEqual(corners);
  });

  it("orients a single picture as ffmpeg's own reading does", async () => {
    const single = await readFile(join(fixtures, "quadrants-single.heic"));
    const changes = [{ turns: 1 }, { turns: 3 }, { mirrorAxis: 0 }, { mirrorAxis: 1 }];
    for (const change of changes) {
      const bytes = oriented(single, change);
      const reference = join(dataDirectory, "reference.png");
      await writeFile(join(dataDirectory, "reference.heic"), bytes);
      await run("ffmpeg", [
        "-v",
        "error",
        "-y",
        "-i",
        join(dataDirectory, "reference.heic"),
        "-frames:v",
        "1",
        reference,
      ]);
      const { preview } = await derive(bytes);
      expect(await cornerColours(preview)).toEqual(await cornerColours(await readFile(reference)));
    }
  });

  it("makes a picture of an HDR transfer function without failing", async () => {
    const hdr = Buffer.from(await readFile(join(fixtures, "quadrants-grid.heic")));
    const at = hdr.indexOf("nclx");
    hdr.writeUInt16BE(16, at + 6); // PQ
    const { preview } = await derive(hdr);
    expect(await sharp(preview).metadata()).toMatchObject({ width: 1101, height: 517 });
  });

  it("fails a damaged tile, a truncated file and a file that is not an image, leaving no temporary files", async () => {
    const grid = await readFile(join(fixtures, "quadrants-grid.heic"));
    const damaged = Buffer.from(grid);
    for (let at = grid.length - 600; at < grid.length - 400; at += 1) damaged.writeUInt8(0xa5, at);
    const bad = [
      damaged,
      grid.subarray(0, grid.length - 700),
      grid.subarray(0, 200),
      Buffer.from("ftypheic".padEnd(64, "x")),
    ];
    for (const bytes of bad) await expect(derive(bytes)).rejects.toThrow();
    expect(await readdir(join(dataDirectory, "tmp")).catch(() => [])).toEqual([]);
    await expect(readdir(join(dataDirectory, "cache/m1"))).rejects.toThrow();
  });

  it("fails a cropped picture instead of showing it wrongly", async () => {
    const cropped = Buffer.from(await readFile(join(fixtures, "quadrants-grid.heic")));
    cropped.write("clap", cropped.indexOf("irot"), "latin1");
    await expect(derive(cropped)).rejects.toThrow(/crop/i);
  });

  it("fails a picture with more pixels than the limit before decoding it", async () => {
    const huge = Buffer.from(await readFile(join(fixtures, "quadrants-grid.heic")));
    const gridData = huge.indexOf(Buffer.from("00000102044d0205", "hex"));
    expect(gridData).toBeGreaterThan(0);
    huge.writeUInt16BE(20_000, gridData + 4);
    huge.writeUInt16BE(20_000, gridData + 6);
    await expect(derive(huge)).rejects.toThrow(/too many pixels/);
  });
});
