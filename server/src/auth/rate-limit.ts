import rateLimit from "@fastify/rate-limit";
import type { FastifyInstance, FastifyRequest, preHandlerAsyncHookHandler } from "fastify";
import { HttpError } from "../api/errors.js";

const timeWindow = "15 minutes";
// The strict limit guards one account from one address; the looser ones stop guessing spread
// over many addresses, and one address trying many accounts.
const attemptsPerUsernameAndAddress = 10;
const attemptsPerUsername = 100;
const attemptsPerAddress = 100;

function usernameOf(request: FastifyRequest): string {
  const { body } = request;
  if (typeof body === "object" && body !== null && "username" in body) {
    if (typeof body.username === "string") return body.username.trim().toLowerCase();
  }
  return "";
}

/**
 * Sets up rate limiting and returns the login hook. It runs before the password is checked, so
 * a correct password never gets through while a limit is reached. Past a limit it answers 429
 * with `Retry-After`.
 */
export async function loginRateLimit(app: FastifyInstance): Promise<preHandlerAsyncHookHandler> {
  // Keys are capped (username 64 characters), so a large cache holds many addresses and accounts.
  await app.register(rateLimit, { global: false, cache: 100_000 });
  const limiters = [
    // No key generator: the plugin's default key groups IPv6 addresses by subnet.
    app.createRateLimit({ max: attemptsPerAddress, timeWindow }),
    app.createRateLimit({
      max: attemptsPerUsernameAndAddress,
      timeWindow,
      keyGenerator: (request) => `pair:${usernameOf(request)}:${request.ip}`,
    }),
    app.createRateLimit({
      max: attemptsPerUsername,
      timeWindow,
      keyGenerator: (request) => `username:${usernameOf(request)}`,
    }),
  ];
  return async (request) => {
    // Look first, then count: attempts that are refused do not add to any count.
    let retryAfterSeconds = 0;
    for (const limiter of limiters) {
      const result = await limiter(request, { increment: false });
      if (!result.isAllowed && result.isExceeded) {
        retryAfterSeconds = Math.max(retryAfterSeconds, result.ttlInSeconds);
      }
    }
    if (retryAfterSeconds > 0) {
      throw new HttpError(429, "Too many sign-in attempts. Try again later.", {
        "retry-after": String(retryAfterSeconds),
      });
    }
    for (const limiter of limiters) await limiter(request);
  };
}
