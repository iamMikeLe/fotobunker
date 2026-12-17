import type { FastifyRequest, onRequestAsyncHookHandler } from "fastify";
import { HttpError } from "../api/errors.js";
import type { Authenticated } from "./service.js";

declare module "fastify" {
  interface FastifyRequest {
    /** Set for every route that is not public. */
    auth: Authenticated | undefined;
  }
  interface FastifyContextConfig {
    /** `public`: no sign-in needed. `admin`: admins only. Missing: any signed-in user. */
    auth?: "public" | "admin";
  }
}

async function authenticate(request: FastifyRequest): Promise<Authenticated> {
  const header = request.headers.authorization;
  const token = header?.startsWith("Bearer ") ? header.slice("Bearer ".length) : undefined;
  const authenticated =
    token === undefined ? undefined : await request.server.auth.authenticate(token);
  if (authenticated === undefined) throw new HttpError(401, "Sign in to continue");
  return authenticated;
}

/**
 * Register this on the API scope: every route in it needs a signed-in user, unless its config
 * says `auth: "public"`, and `auth: "admin"` also needs the admin role.
 */
export const authenticateRequest: onRequestAsyncHookHandler = async (request) => {
  const level = request.routeOptions.config.auth;
  if (level === "public") return;
  const authenticated = await authenticate(request);
  if (level === "admin" && authenticated.user.role !== "admin") {
    throw new HttpError(403, "Only an admin can do this");
  }
  request.auth = authenticated;
};
