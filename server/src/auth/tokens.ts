import { createHash, createHmac, randomBytes, timingSafeEqual } from "node:crypto";

export const accessTokenSeconds = 15 * 60;
export const sessionLifetimeMs = 90 * 24 * 60 * 60 * 1000;

const accessTokenVersion = "v1";

interface AccessClaims {
  userId: string;
  sessionId: string;
}

function sign(secret: string, payload: string): string {
  return createHmac("sha256", secret).update(payload).digest("base64url");
}

function sameText(first: string, second: string): boolean {
  const firstBytes = Buffer.from(first);
  const secondBytes = Buffer.from(second);
  return firstBytes.length === secondBytes.length && timingSafeEqual(firstBytes, secondBytes);
}

/** A signed, short-lived token: `v1.<claims>.<signature>`. */
export function createAccessToken(secret: string, claims: AccessClaims, now: Date): string {
  const expires = Math.floor(now.getTime() / 1000) + accessTokenSeconds;
  const payload = Buffer.from(
    JSON.stringify({ sub: claims.userId, sid: claims.sessionId, exp: expires }),
  ).toString("base64url");
  return `${accessTokenVersion}.${payload}.${sign(secret, `${accessTokenVersion}.${payload}`)}`;
}

/** The claims of a token that is genuine and not expired, otherwise `undefined`. */
export function readAccessToken(
  secret: string,
  token: string,
  now: Date,
): AccessClaims | undefined {
  const [version, payload, signature, ...rest] = token.split(".");
  if (version !== accessTokenVersion || !payload || !signature || rest.length > 0) return undefined;
  if (!sameText(signature, sign(secret, `${version}.${payload}`))) return undefined;
  try {
    const claims: unknown = JSON.parse(Buffer.from(payload, "base64url").toString());
    if (typeof claims !== "object" || claims === null) return undefined;
    if (!("sub" in claims) || !("sid" in claims) || !("exp" in claims)) return undefined;
    const { sub, sid, exp } = claims;
    if (typeof sub !== "string" || typeof sid !== "string" || typeof exp !== "number") {
      return undefined;
    }
    return exp * 1000 > now.getTime() ? { userId: sub, sessionId: sid } : undefined;
  } catch {
    return undefined;
  }
}

/** The token the app keeps is `<session id>.<secret>`; only a hash of the secret is stored. */
export function createRefreshToken(sessionId: string): { token: string; hash: string } {
  const secret = randomBytes(32).toString("base64url");
  return { token: `${sessionId}.${secret}`, hash: hashSecret(secret) };
}

export function readRefreshToken(token: string): { sessionId: string; hash: string } | undefined {
  const [sessionId, secret, ...rest] = token.split(".");
  if (!sessionId || !secret || rest.length > 0) return undefined;
  return { sessionId, hash: hashSecret(secret) };
}

function hashSecret(secret: string): string {
  return createHash("sha256").update(secret).digest("hex");
}

/** Compares two stored hashes in constant time. */
export function sameHash(first: string, second: string): boolean {
  return sameText(first, second);
}
