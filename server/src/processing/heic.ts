import { execFile } from "node:child_process";
import { mkdir, mkdtemp, open, readFile, rm } from "node:fs/promises";
import { join } from "node:path";
import { promisify } from "node:util";
import sharp from "sharp";
import { Value } from "typebox/value";
import { detectFileType, fileTypeHeaderBytes } from "../uploads/file-type.js";
import { heifFilterChain } from "./heif-filters.js";
import { readHeifLayout } from "./heif-layout.js";
import { Probe, pictureOfItem, type Picture } from "./heif-picture.js";
import { previewLongSide } from "./images.js";
import { attachProfile } from "./png-profile.js";

const run = promisify(execFile);

const ffmpegTimeoutMs = 120_000;
const ffprobeTimeoutMs = 30_000;

/** True for a HEIC, HEIF or AVIF file, by its first bytes: sharp can't decode these. */
export async function isHeifFamily(path: string): Promise<boolean> {
  const file = await open(path, "r");
  try {
    const header = Buffer.alloc(fileTypeHeaderBytes);
    const { bytesRead } = await file.read(header, 0, header.length, 0);
    const mime = detectFileType(header.subarray(0, bytesRead))?.mime;
    return mime === "image/heic" || mime === "image/avif";
  } finally {
    await file.close();
  }
}

/**
 * Decodes the primary picture of a HEIC or AVIF file with ffmpeg and returns it as a PNG no larger than the
 * preview size, upright (the file's `irot` and `imir` applied once), with its colour profile attached and,
 * for HDR, tone mapped to SDR. A grid of tiles is put together whole. Throws when the picture, its
 * orientation or its size can't be established, it has more pixels than the limit (checked on the size the
 * file states and on the size ffmpeg decodes), a tile fails to decode, or ffmpeg runs past its timeout. The
 * big frame stays inside ffmpeg; Node only reads the small result from a file below `temporaryDirectory`.
 */
export async function decodeHeif(
  path: string,
  temporaryDirectory: string,
  signal: AbortSignal,
): Promise<Buffer> {
  const layout = await readHeifLayout(path);
  const picture = pictureOfItem(await probe(path, signal), layout);
  const filters = heifFilterChain(picture.layout, layout.transforms, {
    longSide: previewLongSide,
    hdr: picture.hdr,
    colour: layout.colour,
  });
  await mkdir(temporaryDirectory, { recursive: true });
  const folder = await mkdtemp(join(temporaryDirectory, "heif-"));
  try {
    const outputPath = join(folder, "picture.png");
    await run(
      "ffmpeg",
      [
        ...["-v", "error", "-y", "-xerror", "-err_detect", "explode"],
        // One thread per tile: the tiles are decoded all at once
        ...["-threads", "1", "-filter_threads", "1", "-filter_complex_threads", "1"],
        // ffmpeg refuses a frame bigger than the file says, which would show only a corner
        ...["-max_pixels", String(codedPixels(picture.frameWidth, picture.frameHeight))],
        // -display_rotation 0 drops the rotation and mirror ffmpeg would apply to a single picture itself:
        // the file's own are applied once, by the filter graph.
        ...["-protocol_whitelist", "file", "-display_rotation", "0", "-f", "mov"],
        ...inputFilters(picture),
        ...["-i", path],
        ...["-filter_complex", filters.graph],
        ...["-map", "[picture]", "-frames:v", "1", "-update", "1", outputPath],
      ],
      { signal, timeout: ffmpegTimeoutMs, killSignal: "SIGKILL" },
    );
    const png = await readFile(outputPath);
    assertSize(png, filters.width, filters.height);
    return await withProfile(png, filters.toneMapped ? undefined : layout.colour.profile);
  } finally {
    await rm(folder, { recursive: true, force: true });
  }
}

/**
 * Only the parameter sets in the file's header (checked against the size limit) are used for HEVC: those a
 * tile carries in its own data are dropped, as a decoder sets up its buffers from them before the limit
 * on the frame is checked. An AV1 decoder checks the limit first.
 */
function inputFilters(picture: Picture): string[] {
  if (picture.codec !== "hevc") return [];
  // Only the streams of the tiles: another stream of the file (a video, say) is not HEVC
  return picture.layout.tiles.flatMap((tile) => [
    `-bsf:${String(tile.index)}`,
    "filter_units=remove_types=32-34",
  ]);
}

async function probe(path: string, signal: AbortSignal) {
  const { stdout } = await run(
    "ffprobe",
    [
      ...["-v", "error", "-protocol_whitelist", "file", "-f", "mov"],
      ...[
        "-show_entries",
        "stream=index,id,width,height,codec_name,color_transfer,color_primaries,color_space,color_range:stream_group=id,type",
      ],
      ...["-show_entries", "stream_group_components", "-of", "json", path],
    ],
    { signal, timeout: ffprobeTimeoutMs, killSignal: "SIGKILL", maxBuffer: 16 * 1024 * 1024 },
  );
  const probed: unknown = JSON.parse(stdout);
  if (!Value.Check(Probe, probed)) throw new Error("ffprobe gave an unexpected answer");
  return probed;
}

/** The picture ffmpeg made must have the size the file's steps give (shrunk to the preview size). */
function assertSize(png: Buffer, width: number, height: number) {
  const factor = Math.min(1, previewLongSide / Math.max(width, height));
  const [madeWidth, madeHeight] = [png.readUInt32BE(16), png.readUInt32BE(20)];
  if (
    Math.abs(madeWidth - Math.round(width * factor)) > 1 ||
    Math.abs(madeHeight - Math.round(height * factor)) > 1
  ) {
    throw new Error("The decoded picture is not the size the file states");
  }
}

/** The PNG with the file's profile; a profile sharp can't use is left out, the picture is kept. */
async function withProfile(png: Buffer, profile: Buffer | undefined): Promise<Buffer> {
  const tagged = profile ? attachProfile(png, profile) : undefined;
  if (!tagged) return png;
  try {
    await sharp(tagged, { failOn: "error" }).resize(1, 1).raw().toBuffer();
    return tagged;
  } catch {
    return png;
  }
}

/** A decoder works on whole 64 pixel blocks (HEVC and AV1), so the frame may be that much bigger than the picture. */
function codedPixels(width: number, height: number): number {
  const block = 64;
  return Math.ceil(width / block) * block * (Math.ceil(height / block) * block);
}
