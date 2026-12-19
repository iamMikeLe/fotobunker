import { mkdtemp, mkdir, rm, readFile, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import sharp from "sharp";
import { afterEach, beforeEach } from "vitest";
import { createMediaHandlers } from "../../src/processing/media-jobs.js";
import { createLocalDiskStorage } from "../../src/storage/local-disk.js";
import { tileOf } from "./heif-builder.js";

export const fixtures = join(dirname(fileURLToPath(import.meta.url)), "../fixtures");
export const readFixture = (name: string) => readFile(join(fixtures, name));
export const tile = (colour: string, size = "256x256") =>
  tileOf(join(fixtures, `tiles/${colour}-${size}.heic`));

// The fixtures are four coloured quadrants: red top left, green top right, blue bottom left,
// yellow bottom right. See fixtures/README.md for how they were made.
export const upright = ["red", "green", "blue", "yellow"] as const;
export type Corners = readonly [string, string, string, string];

let dataDirectory = "";

/** A temporary data folder for each test; `derive` runs the photo job on bytes in it. */
export function useDataDirectory() {
  beforeEach(async () => {
    dataDirectory = await mkdtemp(join(tmpdir(), "fotobunker-heic-"));
  });
  afterEach(async () => {
    await rm(dataDirectory, { recursive: true, force: true });
  });
  return () => dataDirectory;
}

/** Runs the photo job on a file's bytes and returns the thumbnail and the preview it made. */
export async function derive(bytes: Buffer, name = "photo.heic") {
  await mkdir(join(dataDirectory, "library"), { recursive: true });
  await writeFile(join(dataDirectory, "library", name), bytes);
  const handlers = createMediaHandlers(
    createLocalDiskStorage(dataDirectory),
    join(dataDirectory, "tmp"),
  );
  await handlers["photo-derivatives"]?.(
    {
      id: "job",
      type: "photo-derivatives",
      payload: { mediaId: "m1", sourceKey: `library/${name}` },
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
  if (red > 150 && green < 100 && blue < 100) return "red";
  if (green > 150 && red < 100 && blue < 110) return "green";
  if (blue > 150 && red < 100 && green < 130) return "blue";
  if (red > 150 && green > 150 && blue < 100) return "yellow";
  if (Math.max(red, green, blue) - Math.min(red, green, blue) < 20) return "grey";
  return `other(${[red, green, blue].join(",")})`;
}

/** The pixel a quarter of the way in from each corner: top left, top right, bottom left, bottom right. */
export async function cornerPixels(image: Buffer) {
  const { data, info } = await sharp(image)
    .removeAlpha()
    .raw()
    .toBuffer({ resolveWithObject: true });
  const at = (x: number, y: number): [number, number, number] => {
    const offset = (Math.floor(y) * info.width + Math.floor(x)) * 3;
    return [data.readUInt8(offset), data.readUInt8(offset + 1), data.readUInt8(offset + 2)];
  };
  const [w, h] = [info.width, info.height];
  return [
    at(w / 4, h / 4),
    at((3 * w) / 4, h / 4),
    at(w / 4, (3 * h) / 4),
    at((3 * w) / 4, (3 * h) / 4),
  ];
}

/** The colour names of `cornerPixels`. */
export async function cornerColours(image: Buffer): Promise<Corners> {
  const [a, b, c, d] = (await cornerPixels(image)).map((pixel) => nameOf(...pixel));
  return [a ?? "", b ?? "", c ?? "", d ?? ""];
}
