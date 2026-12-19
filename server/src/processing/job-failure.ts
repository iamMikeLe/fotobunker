import { isQueryError, serializeError } from "../api/logging.js";
import type { Job } from "../database/types.js";

const pathPattern = /(?:\/[^\s'":]+)+/g;
const maxLength = 200;

function withoutPaths(text: string): string {
  return text.replaceAll(pathPattern, "<path>").slice(0, maxLength);
}

export interface JobFailureLog {
  jobType: string;
  mediaId: string | undefined;
  attempts: number;
  message: string;
  errorType?: string;
  code?: string | undefined;
  /** The last line a tool wrote. */
  detail?: string;
}

/**
 * What the log shows of a failed job: its type, the media id, and a short account of the error.
 * ffmpeg's error message holds its whole command with the library path, so only the tool's name,
 * the exit code and the last line it wrote are kept, with every path replaced.
 */
export function describeJobFailure(job: Job, error: unknown): JobFailureLog {
  const fields = {
    jobType: job.type,
    mediaId: typeof job.payload["mediaId"] === "string" ? job.payload["mediaId"] : undefined,
    attempts: job.attempts,
  };
  // A failed query carries its SQL and parameters: show the database error under it instead.
  if (isQueryError(error)) {
    const { type, message, code } = serializeError(error);
    return { ...fields, errorType: type, code, message };
  }
  if (!(error instanceof Error)) return { ...fields, message: "A value was thrown" };
  const command =
    "cmd" in error && typeof error.cmd === "string" ? (error.cmd.split(" ")[0] ?? "") : "";
  const stderr = "stderr" in error && typeof error.stderr === "string" ? error.stderr : "";
  const lastLine = stderr.trim().split("\n").at(-1) ?? "";
  return {
    ...fields,
    errorType: error.name,
    code:
      "code" in error && (typeof error.code === "string" || typeof error.code === "number")
        ? String(error.code)
        : undefined,
    message: withoutPaths(
      command === "" ? (error.message.split("\n")[0] ?? "") : `${command} failed`,
    ),
    ...(lastLine === "" ? {} : { detail: withoutPaths(lastLine) }),
  };
}
