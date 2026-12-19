import { execFile } from "node:child_process";
import { mkdir, mkdtemp, readFile, rm, stat } from "node:fs/promises";
import { join } from "node:path";
import { promisify } from "node:util";

const run = promisify(execFile);

/** HLG and PQ (HDR10) are the transfer functions that need tone mapping to show correctly as SDR. */
const hdrTransfers = new Set(["arib-std-b67", "smpte2084"]);

/** Maps HDR (BT.2020, 10-bit) to BT.709 SDR; without it a poster looks flat and washed out. */
export const toneMapFilter =
  "zscale=t=linear:npl=100,format=gbrpf32le,zscale=p=bt709,tonemap=tonemap=hable:desat=0," +
  "zscale=t=bt709:m=bt709:r=tv,format=yuv420p";

const ffmpegTimeoutMs = 120_000;
const ffprobeTimeoutMs = 30_000;

/**
 * Grabs one frame about a second in (the first frame for a shorter clip) as a PNG. HDR video is tone
 * mapped to SDR, and rotation metadata is applied so the frame is upright. A tool that runs past its
 * timeout is killed and the call fails like any other failure.
 */
export async function grabPoster(
  videoPath: string,
  temporaryDirectory: string,
  signal: AbortSignal,
): Promise<Buffer> {
  await mkdir(temporaryDirectory, { recursive: true });
  const folder = await mkdtemp(join(temporaryDirectory, "poster-"));
  try {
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
        { signal, timeout: ffmpegTimeoutMs, killSignal: "SIGKILL" },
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
    { signal, timeout: ffprobeTimeoutMs, killSignal: "SIGKILL" },
  );
  return hdrTransfers.has(stdout.trim());
}
