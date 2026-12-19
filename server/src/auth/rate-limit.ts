import rateLimit, { normalizeIP } from "@fastify/rate-limit";
import type { FastifyInstance, FastifyRequest, preHandlerAsyncHookHandler } from "fastify";
import { HttpError } from "../api/errors.js";
import { createKnownNetworks } from "./known-networks.js";

const timeWindow = "15 minutes";
// The strict limit counts one account from one network; the looser ones stop guessing spread
// over many networks, and one network trying many accounts. A network that signed in to the
// account recently is not held to the account-wide count, only to its own two.
const attemptsPerUsernameAndAddress = 10;
const attemptsPerUsername = 100;
const attemptsPerAddress = 100;

export interface LoginRateLimit {
  /** Runs before the password is checked; throws 429 when a limit is reached. */
  check: preHandlerAsyncHookHandler;
  /** Call after a right password, so this network is known for this account. */
  remember: (request: FastifyRequest) => void;
}

function usernameOf(request: FastifyRequest): string {
  const { body } = request;
  if (typeof body === "object" && body !== null && "username" in body) {
    if (typeof body.username === "string") return body.username.trim().toLowerCase();
  }
  return "";
}

/**
 * Sets up rate limiting. `check` runs before the password is checked, so a correct password never
 * gets through while a limit that applies to it is reached. Past a limit it answers 429 with `Retry-After`.
 * The known networks are kept in memory like the counts, so a restart clears both.
 */
export async function loginRateLimit(app: FastifyInstance): Promise<LoginRateLimit> {
  // Keys are capped (username 64 characters), so a large cache holds many addresses and accounts.
  await app.register(rateLimit, { global: false, cache: 100_000 });
  const knownNetworks = createKnownNetworks();
  const isKnown = (request: FastifyRequest) =>
    knownNetworks.has(usernameOf(request), normalizeIP(request.ip));
  const always = [
    // No key generator: the plugin's default key groups IPv6 addresses by subnet.
    app.createRateLimit({ max: attemptsPerAddress, timeWindow }),
    app.createRateLimit({
      max: attemptsPerUsernameAndAddress,
      timeWindow,
      keyGenerator: (request) => `pair:${usernameOf(request)}:${normalizeIP(request.ip)}`,
    }),
  ];
  const accountWide = app.createRateLimit({
    max: attemptsPerUsername,
    timeWindow,
    keyGenerator: (request) => `username:${usernameOf(request)}`,
  });
  return {
    check: async (request) => {
      const limiters = isKnown(request) ? always : [...always, accountWide];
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
    },
    remember: (request) => {
      knownNetworks.remember(usernameOf(request), normalizeIP(request.ip));
    },
  };
}
