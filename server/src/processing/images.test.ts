import { mkdtemp, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import sharp from "sharp";
import { describe, expect, it } from "vitest";
import { makeDerivatives } from "./images.js";

const side = 64;
const flat = { create: { width: side, height: side, channels: 3 as const, background: "#369" } };

function progressiveJpeg(chromaSubsampling: "4:2:0" | "4:4:4"): Promise<Buffer> {
  return sharp(flat).jpeg({ progressive: true, chromaSubsampling }).toBuffer();
}

function interlacedPng(channels: 3 | 4, sixteenBit: boolean): Promise<Buffer> {
  const picture = sharp({ create: { ...flat.create, channels } });
  return (sixteenBit ? picture.toColourspace("rgb16") : picture)
    .png({ progressive: true })
    .toBuffer();
}

// A picture that is decoded as a whole needs about this many bytes: its pixels times what each one holds.
const pixels = side * side;

describe("limit for pictures that are decoded as a whole", () => {
  it("accepts a progressive JPEG that fits and refuses one just over", async () => {
    const jpeg = await progressiveJpeg("4:4:4"); // 3 samples of 2 bytes per pixel
    const needed = pixels * 6;
    await expect(makeDerivatives(jpeg, needed)).resolves.toHaveProperty("thumbnail");
    await expect(makeDerivatives(jpeg, needed - 1)).rejects.toThrow(/too large/);
  });

  it("counts the colour planes of a subsampled progressive JPEG at their smaller size", async () => {
    const jpeg = await progressiveJpeg("4:2:0"); // 1.5 samples of 2 bytes per pixel
    const needed = pixels * 3;
    await expect(makeDerivatives(jpeg, needed)).resolves.toHaveProperty("thumbnail");
    await expect(makeDerivatives(jpeg, needed - 1)).rejects.toThrow(/too large/);
  });

  it("accepts an interlaced PNG that fits and refuses one just over, by its decoded bytes", async () => {
    const small = await interlacedPng(3, false); // 3 bytes per pixel
    await expect(makeDerivatives(small, pixels * 3)).resolves.toHaveProperty("preview");
    await expect(makeDerivatives(small, pixels * 3 - 1)).rejects.toThrow(/too large/);
    const deep = await interlacedPng(4, true); // 4 channels of 2 bytes per pixel
    await expect(makeDerivatives(deep, pixels * 8)).resolves.toHaveProperty("preview");
    await expect(makeDerivatives(deep, pixels * 8 - 1)).rejects.toThrow(/too large/);
  });

  it("refuses a progressive JPEG of 90 MP at full colour resolution by the default limit", async () => {
    const jpeg = await sharp({
      create: { width: 9500, height: 9500, channels: 3, background: "#369" },
    })
      .jpeg({ progressive: true, chromaSubsampling: "4:4:4" })
      .toBuffer();
    await expect(makeDerivatives(jpeg)).rejects.toThrow(/too large/);
  });

  it("accepts an ordinary progressive JPEG of 108 MP by the default limit", async () => {
    const jpeg = await sharp({
      create: { width: 12_000, height: 9000, channels: 3, background: "#369" },
    })
      .jpeg({ progressive: true })
      .toBuffer();
    await expect(makeDerivatives(jpeg)).resolves.toHaveProperty("thumbnail");
  }, 30_000);

  it("does not limit other pictures", async () => {
    const baseline = await sharp(flat).jpeg().toBuffer();
    const plain = await sharp({ create: { ...flat.create, channels: 4 } })
      .png()
      .toBuffer();
    const lossless = await sharp(flat).webp({ lossless: true }).toBuffer();
    for (const picture of [baseline, plain, lossless]) {
      await expect(makeDerivatives(picture, 1)).resolves.toHaveProperty("thumbnail");
    }
  });

  it("applies the limit to a file read from disk, too", async () => {
    const directory = await mkdtemp(join(tmpdir(), "images-test-"));
    try {
      const path = join(directory, "progressive.jpg");
      await writeFile(path, await progressiveJpeg("4:4:4"));
      await expect(makeDerivatives(path, pixels * 6 - 1)).rejects.toThrow(/too large/);
      await expect(makeDerivatives(path, pixels * 6)).resolves.toHaveProperty("preview");
    } finally {
      await rm(directory, { recursive: true, force: true });
    }
  });
});
