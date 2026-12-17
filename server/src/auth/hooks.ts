import type { FastifyRequest, preHandlerAsyncHookHandler } from "fastify";
import { HttpError } from "../api/errors.js";
import type { Authenticated } from "./service.js";

declare module "fastify" {
  interface FastifyRequest {
    /** Set by `requireUser` and `requireAdmin`. */
    auth: Authenticated | undefined;
  }
}

async function authenticate(request: FastifyRequest): Promise<Authenticated> {
  const header = request.headers.authorization;
  const token = header?.startsWith("Bearer ") ? header.slice("Bearer ".length) : undefined;
  const authenticated =
    token === undefined ? undefined : await request.server.auth.authenticate(token);
  if (authenticated === undefined) throw new HttpError(401, "Sign in to continue");
  request.auth = authenticated;
  return authenticated;
}

/** Route hook: the request needs a valid access token of an enabled user. */
export const requireUser: preHandlerAsyncHookHandler = async (request) => {
  await authenticate(request);
};

/** Route hook: like `requireUser`, and the user must be an admin. */
export const requireAdmin: preHandlerAsyncHookHandler = async (request) => {
  const { user } = await authenticate(request);
  if (user.role !== "admin") throw new HttpError(403, "Only an admin can do this");
};
