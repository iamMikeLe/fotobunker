import { Value } from "typebox/value";
import { execFile } from "node:child_process";
import { mkdir, mkdtemp, open, readFile, rm } from "node:fs/promises";
import { join } from "node:path";
import { promisify } from "node:util";
import { detectFileType, fileTypeHeaderBytes } from "../uploads/file-type.js";
import { heifFilterChain } from "./heif-filters.js";
import { Probe, pictureOfItem } from "./heif-picture.js";
import { readPrimaryItem } from "./heif-layout.js";
import { previewLongSide } from "./images.js";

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
 * preview size, upright (the file's `irot` and `imir` applied once) and, for HDR, tone mapped to SDR. A grid
 * of tiles is put together whole. Throws when the picture or its orientation can't be established, the
 * picture has more pixels than sharp allows, a tile fails to decode, or ffmpeg runs past its timeout. The
 * big frame stays inside ffmpeg; Node only reads the small result from a file below `temporaryDirectory`.
 */
export async function decodeHeif(
  path: string,
  temporaryDirectory: string,
  signal: AbortSignal,
): Promise<Buffer> {
  const { itemId, transforms } = await readPrimaryItem(path);
  const picture = await findPicture(path, itemId, signal);
  await mkdir(temporaryDirectory, { recursive: true });
  const folder = await mkdtemp(join(temporaryDirectory, "heif-"));
  try {
    const outputPath = join(folder, "picture.png");
    await run(
      "ffmpeg",
      [
        ...["-v", "error", "-y", "-xerror", "-threads", "2"],
        // -display_rotation 0 drops the rotation and mirror ffmpeg would apply to a single picture itself:
        // the file's own are applied once, by the filter graph.
        ...["-protocol_whitelist", "file", "-display_rotation", "0", "-i", path],
        ...[
          "-filter_complex",
          heifFilterChain(picture.layout, transforms, previewLongSide, picture.hdr),
        ],
        ...["-map", "[picture]", "-frames:v", "1", "-update", "1", outputPath],
      ],
      { signal, timeout: ffmpegTimeoutMs, killSignal: "SIGKILL" },
    );
    return await readFile(outputPath);
  } finally {
    await rm(folder, { recursive: true, force: true });
  }
}

async function findPicture(path: string, itemId: number, signal: AbortSignal) {
  const { stdout } = await run(
    "ffprobe",
    [
      ...["-v", "error", "-protocol_whitelist", "file"],
      ...["-show_entries", "stream=index,id,width,height,color_transfer:stream_group=id,type"],
      ...["-show_entries", "stream_group_components", "-of", "json", path],
    ],
    { signal, timeout: ffprobeTimeoutMs, killSignal: "SIGKILL", maxBuffer: 16 * 1024 * 1024 },
  );
  const probed: unknown = JSON.parse(stdout);
  if (!Value.Check(Probe, probed)) throw new Error("ffprobe gave an unexpected answer");
  return pictureOfItem(probed, itemId);
}
