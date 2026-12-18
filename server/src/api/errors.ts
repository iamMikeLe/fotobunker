import type { FastifyError, FastifyInstance, FastifyReply } from "fastify";
import { Type } from "typebox";
import { component } from "./components.js";

export const errorResponseComponent = component(
  "ErrorResponse",
  Type.Object(
    {
      code: Type.String({
        description: "Stable machine-readable code, for example `validation_failed`",
      }),
      message: Type.String({ description: "Human-readable explanation" }),
    },
    { description: "The one error shape every route uses" },
  ),
);
export const ErrorResponse = errorResponseComponent.ref;

interface ErrorBody {
  code: string;
  message: string;
}

/** Throw this from a handler or hook to answer with `statusCode` and the error shape. */
export class HttpError extends Error {
  constructor(
    readonly statusCode: number,
    message: string,
    /** Response headers to send with the error, for example `Retry-After`. */
    readonly headers: Record<string, string> = {},
  ) {
    super(message);
  }
}

/** Responses every authenticated route can give, plus 501 for routes not built yet. */
export const authenticatedErrors = {
  400: ErrorResponse,
  401: ErrorResponse,
  501: ErrorResponse,
} as const;

export const adminErrors = { ...authenticatedErrors, 403: ErrorResponse } as const;

/** Handler body for a route that is in the contract but not built yet. */
export function notImplemented(reply: Pick<FastifyReply, "code">): ErrorBody {
  reply.code(501);
  return { code: "not_implemented", message: "This route is not built yet" };
}

// Clients see these codes, never Fastify's own `FST_ERR_*` names.
export const codesByStatus: Record<number, string> = {
  400: "bad_request",
  401: "unauthorized",
  403: "forbidden",
  404: "not_found",
  405: "method_not_allowed",
  409: "conflict",
  413: "payload_too_large",
  415: "unsupported_media_type",
  429: "too_many_requests",
};

/** Makes validation failures, unknown routes and thrown errors all answer with the error shape. */
export function registerErrorHandling(app: FastifyInstance): void {
  app.setErrorHandler((error: FastifyError, _request, reply) => {
    if (error.validation !== undefined) {
      return reply.code(400).send({ code: "validation_failed", message: error.message });
    }
    if (error instanceof HttpError) void reply.headers(error.headers);
    const statusCode = error.statusCode ?? 500;
    if (statusCode >= 500) {
      return reply
        .code(statusCode)
        .send({ code: "internal_error", message: "Something went wrong on the server" });
    }
    return reply
      .code(statusCode)
      .send({ code: codesByStatus[statusCode] ?? "request_failed", message: error.message });
  });
  app.setNotFoundHandler((_request, reply) =>
    reply.code(404).send({ code: "not_found", message: "No such route" }),
  );
}
