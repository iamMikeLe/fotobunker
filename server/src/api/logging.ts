import type { FastifyServerOptions } from "fastify";
import type { Writable } from "node:stream";
import type { LogLevel } from "../config/config.js";

/**
 * What an error shows in the log: its type, message, code and stack, and nothing else. A failed
 * query (Drizzle) carries the SQL and its parameters, and a database error can carry the offending
 * values, so a query error is replaced by the database error underneath it.
 */
export function serializeError(error: unknown) {
  let current = error;
  while (current instanceof Error && "params" in current && current.cause !== undefined) {
    current = current.cause;
  }
  if (!(current instanceof Error))
    return { type: "NonError", message: "A value was thrown", stack: "" };
  return {
    type: current.name,
    message: current.message,
    ...("code" in current && typeof current.code === "string" ? { code: current.code } : {}),
    stack: current.stack ?? "",
  };
}

/**
 * The logger settings. Requests are never written out whole: only the method and the route
 * pattern, so no header, body, file name or query string reaches the log.
 */
export function loggerOptions(level: LogLevel, stream: Writable | undefined) {
  const options: Exclude<FastifyServerOptions["logger"], boolean | undefined> = {
    level,
    serializers: {
      err: serializeError,
      req: (request: { method?: string; routeOptions?: { url?: string } }) => ({
        method: request.method,
        route: request.routeOptions?.url,
      }),
    },
  };
  return stream ? { ...options, stream } : options;
}
