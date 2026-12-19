import { serializeError } from "./api/logging.js";
import { ConfigError } from "./config/config.js";

/** The message printed when the server cannot start. */
export function describeFailure(error: unknown, dataDirectory: string | undefined): string {
  if (error instanceof ConfigError) return `Configuration error: ${error.message}`;
  if (error instanceof Error && "code" in error) {
    if (error.code === "EACCES" && "syscall" in error && error.syscall === "listen") {
      return `Cannot listen on the port: ${error.message}. Use a port above 1023 or allow it.`;
    }
    if (error.code === "EACCES" || error.code === "EPERM") {
      return `Cannot write to DATA_DIR (${dataDirectory ?? "unknown"}): ${error.message}. The container runs as uid 1000; give that user the folder.`;
    }
    if (error.code === "EADDRINUSE") return `Cannot listen: ${error.message}. Change PORT.`;
  }
  // The same serializer as the log: it shows the causes and leaves out the values of a failed query.
  return JSON.stringify(serializeError(error), null, 2);
}
