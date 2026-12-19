import { describe, expect, it } from "vitest";
import { detectFileType } from "./file-type.js";

function ftyp(brand: string): Buffer {
  return Buffer.concat([Buffer.from([0, 0, 0, 24]), Buffer.from(`ftyp${brand}`), Buffer.alloc(12)]);
}

describe("detectFileType", () => {
  it("recognises a JPEG, a PNG and a WebP by their first bytes", () => {
    expect(detectFileType(Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0, 0, 0, 0, 0, 0, 0, 0]))).toEqual({
      kind: "photo",
      mime: "image/jpeg",
      extension: "jpg",
    });
    expect(detectFileType(Buffer.from("89504e470d0a1a0a00000000", "hex"))?.mime).toBe("image/png");
    expect(detectFileType(Buffer.from("RIFF\0\0\0\0WEBPVP8 ", "latin1"))?.mime).toBe("image/webp");
  });

  it("tells a video from a HEIC photo by the ftyp brand", () => {
    expect(detectFileType(ftyp("isom"))).toMatchObject({ kind: "video", mime: "video/mp4" });
    expect(detectFileType(ftyp("qt  "))).toMatchObject({ kind: "video", extension: "mov" });
    expect(detectFileType(ftyp("heic"))).toMatchObject({ kind: "photo", mime: "image/heic" });
  });

  it("accepts an AVIF photo by its ftyp brand", () => {
    expect(detectFileType(ftyp("avif"))).toMatchObject({
      kind: "photo",
      mime: "image/avif",
      extension: "avif",
    });
    expect(detectFileType(ftyp("avis"))).toMatchObject({ kind: "photo", mime: "image/avif" });
  });

  it("refuses text, scripts and files that are too short", () => {
    expect(detectFileType(Buffer.from("<?php echo 1; ?>   "))).toBeUndefined();
    expect(detectFileType(Buffer.from([0xff, 0xd8]))).toBeUndefined();
    expect(detectFileType(ftyp("zzzz"))).toBeUndefined();
  });
});
