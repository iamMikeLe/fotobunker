import type { FastifyRequest } from "fastify";
import type { User } from "../database/types.js";
import { HttpError } from "./errors.js";

/** The user a route's request belongs to. The auth hook has set it on every route that is not public. */
export function signedInUser(request: FastifyRequest): User {
  if (request.auth === undefined) throw new HttpError(401, "Sign in to continue");
  return request.auth.user;
}
