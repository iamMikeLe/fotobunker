import { randomBytes, randomUUID } from "node:crypto";
import type { User } from "../database/types.js";
import { canAct } from "../users/removal.js";
import type { SettingsStore } from "../settings/store.js";
import { prepareDecoyHash, verifyPassword } from "./passwords.js";
import type { AuthStore } from "./store.js";
import {
  accessTokenSeconds,
  createAccessToken,
  createRefreshToken,
  readAccessToken,
  readRefreshToken,
  sameHash,
  sessionLifetimeMs,
} from "./tokens.js";

export interface TokenSet {
  accessToken: string;
  refreshToken: string;
  expiresInSeconds: number;
  userId: string;
  role: User["role"];
}

export interface Authenticated {
  user: User;
  sessionId: string;
}

export interface AuthService {
  /** Loads the token signing key and the decoy hash; call once, after the migrations. */
  start: () => Promise<void>;
  /** Tokens for a right password, `undefined` for anything else (the caller cannot tell which part failed). */
  login: (username: string, password: string, deviceName: string) => Promise<TokenSet | undefined>;
  /** Rotates the refresh token. A token that was already used revokes its session. */
  refresh: (refreshToken: string) => Promise<TokenSet | undefined>;
  /** Revokes the caller's own session, and the one the refresh token names if it is theirs too. */
  logout: (userId: string, sessionId: string, refreshToken: string) => Promise<void>;
  /** The user behind an access token, if the token, its session and the user are all still good. */
  authenticate: (accessToken: string) => Promise<Authenticated | undefined>;
}

interface Options {
  store: AuthStore;
  settings: SettingsStore;
  now?: () => Date;
}

const signingKeySetting = "access_token_signing_key";

export function createAuthService({
  store,
  settings,
  now = () => new Date(),
}: Options): AuthService {
  let signingKey: string | undefined;
  const secret = () => {
    if (signingKey === undefined) throw new Error("The auth service was not started");
    return signingKey;
  };

  function issue(user: User, sessionId: string, refreshToken: string): TokenSet {
    return {
      accessToken: createAccessToken(secret(), { userId: user.id, sessionId }, now()),
      refreshToken,
      expiresInSeconds: accessTokenSeconds,
      userId: user.id,
      role: user.role,
    };
  }

  return {
    async start() {
      // Created once and kept in the database, so tokens survive a restart.
      signingKey = await settings.setIfMissing(
        signingKeySetting,
        randomBytes(32).toString("base64url"),
        now(),
      );
      await prepareDecoyHash();
    },

    async login(username, password, deviceName) {
      const user = await store.findUserByUsername(username.trim().toLowerCase());
      const passwordMatches = await verifyPassword(user?.passwordHash, password);
      if (user === undefined || !passwordMatches || !canAct(user)) return undefined;
      const sessionId = randomUUID();
      const refresh = createRefreshToken(sessionId);
      const current = now();
      await store.insertSession({
        id: sessionId,
        userId: user.id,
        refreshTokenHash: refresh.hash,
        deviceName,
        expiresAt: new Date(current.getTime() + sessionLifetimeMs),
        lastUsedAt: current,
      });
      return issue(user, sessionId, refresh.token);
    },

    async refresh(refreshToken) {
      const presented = readRefreshToken(refreshToken);
      if (presented === undefined) return undefined;
      const session = await store.findSession(presented.sessionId);
      if (session === undefined) return undefined;
      const current = now();
      const reused = !sameHash(session.refreshTokenHash, presented.hash);
      const user = reused ? undefined : await store.findUserById(session.userId);
      if (user === undefined || session.expiresAt <= current || !canAct(user)) {
        await store.deleteSession(session.id);
        return undefined;
      }
      const next = createRefreshToken(session.id);
      const rotated = await store.rotateSession(session.id, session.refreshTokenHash, {
        refreshTokenHash: next.hash,
        expiresAt: new Date(current.getTime() + sessionLifetimeMs),
        lastUsedAt: current,
      });
      if (!rotated) {
        // Another request used the same token first.
        await store.deleteSession(session.id);
        return undefined;
      }
      return issue(user, session.id, next.token);
    },

    async logout(userId, sessionId, refreshToken) {
      await store.deleteSession(sessionId, userId);
      const presented = readRefreshToken(refreshToken);
      if (presented !== undefined) await store.deleteSession(presented.sessionId, userId);
    },

    async authenticate(accessToken) {
      const claims = readAccessToken(secret(), accessToken, now());
      if (claims === undefined) return undefined;
      const session = await store.findSession(claims.sessionId);
      if (session?.userId !== claims.userId) return undefined;
      const user = await store.findUserById(claims.userId);
      if (user === undefined || !canAct(user)) return undefined;
      return { user, sessionId: session.id };
    },
  };
}
