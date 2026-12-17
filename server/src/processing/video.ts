import { execFile } from "node:child_process";
import { createWriteStream } from "node:fs";
import { mkdtemp, readFile, rm, stat } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import type { Readable } from "node:stream";
import { pipeline } from "node:stream/promises";
import { promisify } from "node:util";

const run = promisify(execFile);

/** HLG and PQ (HDR10) are the transfer functions that need tone mapping to show correctly as SDR. */
const hdrTransfers = new Set(["arib-std-b67", "smpte2084"]);

/** Maps HDR (BT.2020, 10-bit) to BT.709 SDR; without it a poster looks flat and washed out. */
const toneMapFilter =
  "zscale=t=linear:npl=100,format=gbrpf32le,zscale=p=bt709,tonemap=tonemap=hable:desat=0," +
  "zscale=t=bt709:m=bt709:r=tv,format=yuv420p";

/**
 * Grabs one frame about a second in (the first frame for a shorter clip) as a PNG. HDR video is tone
 * mapped to SDR, and rotation metadata is applied so the frame is upright. ffmpeg needs a seekable
 * file, so the video is copied to a temporary folder for the duration of the call.
 */
export async function grabPoster(video: Readable, signal: AbortSignal): Promise<Buffer> {
  const folder = await mkdtemp(join(tmpdir(), "fotobunker-poster-"));
  try {
    const videoPath = join(folder, "video");
    await pipeline(video, createWriteStream(videoPath), { signal });
    const filter = (await isHdr(videoPath, signal)) ? ["-vf", toneMapFilter] : [];
    const posterPath = join(folder, "poster.png");
    for (const seek of ["1", "0"]) {
      await run(
        "ffmpeg",
        [
          "-v",
          "error",
          "-y",
          "-ss",
          seek,
          "-i",
          videoPath,
          ...filter,
          "-frames:v",
          "1",
          posterPath,
        ],
        { signal },
      );
      if ((await stat(posterPath).catch(() => undefined))?.size) return await readFile(posterPath);
    }
    throw new Error("ffmpeg found no video frame");
  } finally {
    await rm(folder, { recursive: true, force: true });
  }
}

async function isHdr(videoPath: string, signal: AbortSignal): Promise<boolean> {
  const { stdout } = await run(
    "ffprobe",
    [
      "-v",
      "error",
      "-select_streams",
      "v:0",
      "-show_entries",
      "stream=color_transfer",
      "-of",
      "csv=p=0",
      videoPath,
    ],
    { signal },
  );
  return hdrTransfers.has(stdout.trim());
}
