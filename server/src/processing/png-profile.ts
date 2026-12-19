import { crc32, deflateSync } from "node:zlib";

const pngSignatureBytes = 8;
const headerChunkBytes = 25;

/**
 * The PNG with an ICC profile attached, so that sharp converts its colours to sRGB. Returns nothing when the
 * profile is not an RGB profile of the size it says: a profile the file carries is untrusted.
 */
export function attachProfile(png: Buffer, profile: Buffer): Buffer | undefined {
  const valid =
    profile.length >= 128 &&
    profile.readUInt32BE(0) === profile.length &&
    profile.toString("latin1", 36, 40) === "acsp" &&
    profile.toString("latin1", 16, 20) === "RGB ";
  if (!valid) return undefined;
  const data = Buffer.concat([Buffer.from("p\0\0", "latin1"), deflateSync(profile)]);
  const type = Buffer.from("iCCP", "latin1");
  const chunk = Buffer.alloc(data.length + 12);
  chunk.writeUInt32BE(data.length, 0);
  type.copy(chunk, 4);
  data.copy(chunk, 8);
  chunk.writeUInt32BE(crc32(Buffer.concat([type, data])), data.length + 8);
  const split = pngSignatureBytes + headerChunkBytes;
  return Buffer.concat([png.subarray(0, split), chunk, png.subarray(split)]);
}
