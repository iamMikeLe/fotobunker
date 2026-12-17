import type { FastifyError, FastifyInstance, FastifyReply } from "fastify";
import { Type, type Static } from "typebox";

export const ErrorResponse = Type.Object(
  {
    code: Type.String({
      description: "Stable machine-readable code, for example `validation_failed`",
    }),
    message: Type.String({ description: "Human-readable explanation" }),
  },
  { title: "ErrorResponse", description: "The one error shape every route uses" },
);
export type ErrorResponse = Static<typeof ErrorResponse>;

/** Responses every authenticated route can give, plus 501 for routes not built yet. */
export const authenticatedErrors = {
  400: ErrorResponse,
  401: ErrorResponse,
  501: ErrorResponse,
} as const;

export const adminErrors = { ...authenticatedErrors, 403: ErrorResponse } as const;

/** Handler body for a route that is in the contract but not built yet. */
export function notImplemented(reply: Pick<FastifyReply, "code">): ErrorResponse {
  reply.code(501);
  return { code: "not_implemented", message: "This route is not built yet" };
}

/** Makes validation failures, unknown routes and thrown errors all answer with the error shape. */
export function registerErrorHandling(app: FastifyInstance): void {
  app.setErrorHandler((error: FastifyError, _request, reply) => {
    if (error.validation !== undefined) {
      return reply.code(400).send({ code: "validation_failed", message: error.message });
    }
    const statusCode = error.statusCode ?? 500;
    if (statusCode >= 500) {
      return reply
        .code(statusCode)
        .send({ code: "internal_error", message: "Something went wrong on the server" });
    }
    return reply.code(statusCode).send({ code: error.code.toLowerCase(), message: error.message });
  });
  app.setNotFoundHandler((_request, reply) =>
    reply.code(404).send({ code: "not_found", message: "No such route" }),
  );
}
