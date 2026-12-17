import rateLimit from "@fastify/rate-limit";
import type { FastifyInstance, FastifyRequest, preHandlerAsyncHookHandler } from "fastify";
import { HttpError } from "../api/errors.js";

const timeWindow = "15 minutes";
const attemptsPerUsername = 10;
const attemptsPerAddress = 100;

function usernameOf(request: FastifyRequest): string {
  const { body } = request;
  if (typeof body === "object" && body !== null && "username" in body) {
    if (typeof body.username === "string") return body.username.trim().toLowerCase();
  }
  return "";
}

/** Sets up rate limiting and returns the login hook: it answers 429 past either limit. */
export async function loginRateLimit(app: FastifyInstance): Promise<preHandlerAsyncHookHandler> {
  await app.register(rateLimit, { global: false });
  const limiters = [
    app.createRateLimit({
      max: attemptsPerAddress,
      timeWindow,
      keyGenerator: (request) => `address:${request.ip}`,
    }),
    app.createRateLimit({
      max: attemptsPerUsername,
      timeWindow,
      keyGenerator: (request) => `username:${usernameOf(request)}`,
    }),
  ];
  return async (request) => {
    for (const limiter of limiters) {
      const result = await limiter(request);
      // `isAllowed` is only true for allow-listed keys; a counted request is over the limit when `isExceeded`
      if (!result.isAllowed && result.isExceeded) {
        throw new HttpError(
          429,
          `Too many sign-in attempts. Try again in ${String(Math.ceil(result.ttlInSeconds / 60))} minutes.`,
        );
      }
    }
  };
}
