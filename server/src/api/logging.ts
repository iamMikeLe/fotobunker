import { LogController, type FastifyRequest, type FastifyServerOptions } from "fastify";
import type { Writable } from "node:stream";
import type { LogLevel } from "../config/config.js";

const maxCauseDepth = 3;

export interface SerializedError {
  type: string;
  message: string;
  code?: string;
  stack?: string;
  cause?: SerializedError;
}

/** Drizzle's error for a failed query: it carries the SQL and its parameters. */
export function isQueryError(error: unknown): boolean {
  return error instanceof Error && "params" in error;
}

/**
 * What an error shows in the log: its type, message, code and stack, and the same for its causes
 * (without their stacks, down to a limited depth). Nothing else of it is shown. A failed query
 * (Drizzle) carries the SQL and its parameters, and a database error can carry the offending
 * values, so a query error is replaced by the database error underneath it.
 */
export function serializeError(error: unknown, depth = 0): SerializedError {
  let current = error;
  while (isQueryError(current)) {
    if (!(current instanceof Error) || current.cause === undefined) {
      return {
        type: current instanceof Error ? current.constructor.name : "NonError",
        message: "",
      };
    }
    current = current.cause;
  }
  if (!(current instanceof Error)) return { type: "NonError", message: "A value was thrown" };
  return {
    type: current.name,
    message: current.message,
    ...("code" in current && typeof current.code === "string" ? { code: current.code } : {}),
    ...(depth === 0 ? { stack: current.stack ?? "" } : {}),
    ...(current.cause !== undefined && depth < maxCauseDepth
      ? { cause: serializeError(current.cause, depth + 1) }
      : {}),
  };
}

/**
 * Request logging is off, which also silences Fastify's own line for a file stream that fails after
 * the answer began. That one is wanted: a warning, except for a client that simply went away.
 */
class ErrorsOnlyLogController extends LogController {
  override streamError(error: Error, request: FastifyRequest): void {
    if ("code" in error && error.code === "ERR_STREAM_PREMATURE_CLOSE") return;
    request.log.warn(
      { err: error, method: request.method, route: request.routeOptions.url },
      "response stream failed",
    );
  }
}

export const logController = new ErrorsOnlyLogController({ disableRequestLogging: true });

/**
 * The logger settings. Requests are never written out whole: only the method and the route
 * pattern, so no header, body, file name or query string reaches the log.
 */
export function loggerOptions(level: LogLevel, stream: Writable | undefined) {
  const options: Exclude<FastifyServerOptions["logger"], boolean | undefined> = {
    level,
    serializers: {
      err: (error: unknown) => ({ stack: "", ...serializeError(error) }),
      req: (request: { method?: string; routeOptions?: { url?: string } }) => ({
        method: request.method,
        route: request.routeOptions?.url,
      }),
    },
  };
  return stream ? { ...options, stream } : options;
}
