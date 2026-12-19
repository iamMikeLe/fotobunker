import sharp from "sharp";
import { describe, expect, it } from "vitest";
import { makeDerivatives } from "../src/processing/images.js";
import { box, buildHeif, gridData, ispe, type Item } from "./helpers/heif-builder.js";
import { cornerPixels, derive, readFixture, tile, useDataDirectory } from "./helpers/heic.js";

useDataDirectory();

// The P3 fixtures are four flat colours given as Display P3 numbers
const colours = [
  [230, 120, 60],
  [60, 180, 90],
  [50, 90, 200],
  [200, 180, 40],
];

/** The same four colours, as the JPEG path makes them: a JPEG with the Display P3 profile. */
async function throughJpeg() {
  const [w, h] = [300, 200];
  const raw = Buffer.alloc(w * h * 3);
  for (let y = 0; y < h; y += 1) {
    for (let x = 0; x < w; x += 1) {
      const colour = colours[(y >= h / 2 ? 2 : 0) + (x >= w / 2 ? 1 : 0)] ?? [];
      raw.set(colour, (y * w + x) * 3);
    }
  }
  const jpeg = await sharp(raw, { raw: { width: w, height: h, channels: 3 } })
    .withIccProfile("p3")
    .jpeg({ quality: 100, chromaSubsampling: "4:4:4" })
    .toBuffer();
  return cornerPixels((await makeDerivatives(jpeg)).preview);
}

function expectClose(actual: number[][], expected: number[][], tolerance = 8) {
  for (const [corner, pixel] of actual.entries()) {
    for (const [channel, value] of pixel.entries()) {
      const wanted = expected[corner]?.[channel] ?? 999;
      expect(Math.abs(value - wanted)).toBeLessThanOrEqual(tolerance);
    }
  }
}

describe("HEIC and AVIF colours", { timeout: 60_000 }, () => {
  it("gives a Display P3 grid the colours the JPEG path gives the same picture", async () => {
    const expected = await throughJpeg();
    const { preview } = await derive(await readFixture("p3-grid.heic"));
    expectClose(await cornerPixels(preview), expected);
    // The numbers stored in the file are P3's: without the profile the first corner would be about (217, 125, 72)
    expect(Math.abs((expected[0]?.[0] ?? 0) - 217)).toBeGreaterThan(8);
  });

  it("gives a single AVIF with a P3 profile the same colours", async () => {
    const { preview } = await derive(await readFixture("p3-single.avif"), "photo.avif");
    expectClose(await cornerPixels(preview), await throughJpeg());
  });

  it("converts P3 named only by an nclx box", async () => {
    const grid = Buffer.from(await readFixture("p3-grid.heic"));
    // Turn the profile box into an nclx box (primaries 12, transfer 13, matrix 6, full range)
    const at = grid.indexOf("prof") - 8; // the start of the colr box
    grid.write("nclx", at + 8, "latin1");
    grid.writeUInt16BE(12, at + 12);
    grid.writeUInt16BE(13, at + 14);
    grid.writeUInt16BE(6, at + 16);
    grid.writeUInt8(0x80, at + 18);
    const { preview } = await derive(grid);
    expectClose(await cornerPixels(preview), await throughJpeg(), 8);
  });

  it("tone maps a 10-bit HDR AVIF the same, with or without a colour box naming it", async () => {
    const hdr = await readFixture("hdr-pq.avif");
    const unnamed = Buffer.from(hdr);
    unnamed.write("cdef", unnamed.indexOf("colr"), "latin1");
    const named = await derive(hdr, "named.avif");
    const bare = await derive(unnamed, "bare.avif");
    const namedPixels = await cornerPixels(named.preview);
    expectClose(await cornerPixels(bare.preview), namedPixels, 3);
    // Tone mapped: the red of the picture is red, not the near black a PQ signal read as SDR gives
    expect(namedPixels[0]?.[0]).toBeGreaterThan(120);
  });

  /** Two 256 px HDR tiles side by side, as a grid; `named` is the colour box of the grid, if any. */
  function hdrGrid(kind: "pq" | "hlg", named?: Buffer) {
    const made = tile(`hdr-${kind}`);
    const tiles: Item[] = [1, 2].map((id) => ({
      id,
      type: "hvc1",
      data: made.data,
      props: [ispe(256, 256), made.hvcC],
      hidden: true,
      refs: undefined,
    }));
    const grid: Item = {
      id: 10,
      type: "grid",
      data: gridData(1, 2, 512, 256),
      props: [ispe(512, 256), ...(named ? [named] : [])],
      refs: { dimg: [1, 2] },
    };
    return buildHeif({ items: [...tiles, grid], primary: 10 });
  }

  /** The single picture of the same tile, which names its HDR in the picture data only. */
  function hdrSingle(kind: "pq" | "hlg", extra: Buffer[] = []) {
    const made = tile(`hdr-${kind}`);
    const items: Item[] = [
      { id: 1, type: "hvc1", data: made.data, props: [ispe(256, 256), made.hvcC, ...extra] },
    ];
    return buildHeif({ items, primary: 1 });
  }

  const nclx = (primaries: number, transfer: number, matrix: number) =>
    box(
      "colr",
      Buffer.from("nclx"),
      Buffer.from([primaries >> 8, primaries & 255, transfer >> 8, transfer & 255]),
      Buffer.from([matrix >> 8, matrix & 255, 0]),
    );

  it.each(["pq", "hlg"] as const)(
    "tone maps a 10-bit %s grid whose HDR is named only in the picture data",
    async (kind) => {
      const single = await cornerPixels((await derive(hdrSingle(kind))).preview);
      const grid = await cornerPixels((await derive(hdrGrid(kind), "grid.heic")).preview);
      expect(single[0]?.[2]).toBeGreaterThan(60);
      expectClose([grid[0] ?? [0, 0, 0]], [single[0] ?? [0, 0, 0]], 3);
    },
  );

  it("tone maps a 10-bit HLG grid named by an nclx box", async () => {
    const single = await cornerPixels((await derive(hdrSingle("hlg"))).preview);
    const grid = await derive(hdrGrid("hlg", nclx(9, 18, 9)), "grid.heic");
    expectClose([(await cornerPixels(grid.preview))[0] ?? [0, 0, 0]], [single[0] ?? [0, 0, 0]], 3);
  });

  it("leaves an ICC profile off a picture that was tone mapped", async () => {
    const { icc } = await sharp({
      create: { width: 8, height: 8, channels: 3, background: "#000" },
    })
      .withIccProfile("p3")
      .png()
      .toBuffer()
      .then((png) => sharp(png).metadata());
    const profile = box("colr", Buffer.from("prof"), icc ?? Buffer.alloc(0));
    const plain = await cornerPixels((await derive(hdrSingle("pq"))).preview);
    const tagged = await derive(hdrSingle("pq", [profile]), "tagged.heic");
    expect(icc?.length).toBeGreaterThan(128);
    expectClose([(await cornerPixels(tagged.preview))[0] ?? [0, 0, 0]], [plain[0] ?? [0, 0, 0]], 2);
  });

  const brokenProfile = (size: number, damaged: boolean) => {
    const profile = Buffer.alloc(size);
    profile.writeUInt32BE(size, 0);
    profile.write("RGB ", 16, "latin1");
    profile.write("acsp", 36, "latin1");
    if (damaged) profile.fill(0xff, 128);
    return profile;
  };

  it.each([
    ["damaged", brokenProfile(2000, true)],
    ["too large", brokenProfile(600 * 1024, false)],
    ["not a profile", Buffer.from("not a profile at all")],
  ])("still makes the picture when the profile is %s", async (_name, profile) => {
    const red = tile("red");
    const items: Item[] = [
      {
        id: 1,
        type: "hvc1",
        data: red.data,
        props: [ispe(256, 256), red.hvcC, box("colr", Buffer.from("prof"), profile)],
      },
    ];
    const { preview } = await derive(buildHeif({ items, primary: 1 }));
    const [first] = await cornerPixels(preview);
    expect(first?.[0]).toBeGreaterThan(150);
  });
});
