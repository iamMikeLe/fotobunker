export interface DetectedType {
  kind: "photo" | "video";
  mime: string;
  extension: string;
}

/** Enough bytes to tell every supported type apart. */
export const fileTypeHeaderBytes = 32;

const photoBrands = new Set(["heic", "heix", "hevc", "hevx", "heim", "heis", "mif1", "msf1"]);
const videoBrands = new Set(["isom", "iso2", "mp41", "mp42", "avc1", "dash", "m4v ", "mmp4"]);

/** The photo or video type the first bytes of a file show, or undefined for anything else. */
export function detectFileType(header: Buffer): DetectedType | undefined {
  if (header.length < 12) return undefined;
  if (header[0] === 0xff && header[1] === 0xd8 && header[2] === 0xff) {
    return { kind: "photo", mime: "image/jpeg", extension: "jpg" };
  }
  if (header.subarray(0, 8).equals(Buffer.from("89504e470d0a1a0a", "hex"))) {
    return { kind: "photo", mime: "image/png", extension: "png" };
  }
  if (header.toString("latin1", 0, 4) === "RIFF" && header.toString("latin1", 8, 12) === "WEBP") {
    return { kind: "photo", mime: "image/webp", extension: "webp" };
  }
  if (header.toString("latin1", 4, 8) === "ftyp") {
    const brand = header.toString("latin1", 8, 12);
    if (photoBrands.has(brand)) return { kind: "photo", mime: "image/heic", extension: "heic" };
    if (brand === "avif" || brand === "avis") {
      return { kind: "photo", mime: "image/avif", extension: "avif" };
    }
    if (brand === "qt  ") return { kind: "video", mime: "video/quicktime", extension: "mov" };
    if (videoBrands.has(brand)) return { kind: "video", mime: "video/mp4", extension: "mp4" };
  }
  return undefined;
}
