import type { Database } from "../database/connection.js";
import type { NewSession, NewUser, Session, User } from "../database/types.js";
import { createPostgresStore } from "./store.postgres.js";
import { createSqliteStore } from "./store.sqlite.js";

/** What changes on a session when its refresh token rotates. */
export interface SessionRotation {
  refreshTokenHash: string;
  expiresAt: Date;
  lastUsedAt: Date;
}

/** The queries sign-in needs, the same on SQLite and Postgres. */
export interface AuthStore {
  countUsers: () => Promise<number>;
  findUserByUsername: (username: string) => Promise<User | undefined>;
  findUserById: (id: string) => Promise<User | undefined>;
  insertUser: (user: NewUser) => Promise<void>;
  insertSession: (session: NewSession) => Promise<void>;
  findSession: (id: string) => Promise<Session | undefined>;
  /** Swaps the refresh token hash only if it is still `expectedHash`; false when it was not. */
  rotateSession: (id: string, expectedHash: string, change: SessionRotation) => Promise<boolean>;
  /** Deletes a session; with `userId`, only if it belongs to that user. */
  deleteSession: (id: string, userId?: string) => Promise<void>;
  /** Deletes every session that expired at or before `now`, in one statement; resolves to how many. */
  deleteExpiredSessions: (now: Date) => Promise<number>;
}

export function createAuthStore(database: Database): AuthStore {
  return database.dialect === "sqlite"
    ? createSqliteStore(database.db)
    : createPostgresStore(database.db);
}
