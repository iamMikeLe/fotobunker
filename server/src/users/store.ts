import type { Database } from "../database/connection.js";
import type { NewUser, User } from "../database/types.js";
import { createPostgresUserStore } from "./store.postgres.js";
import { createSqliteUserStore } from "./store.sqlite.js";

/** What an admin can change on a user; the username is not here because it never changes. */
export type UserChange = Partial<Pick<User, "passwordHash" | "role" | "quotaBytes" | "disabledAt">>;

export interface ChangeOptions {
  /** Delete the user's sessions in the same transaction. */
  revokeSessions: boolean;
  /** The change disables or demotes an active admin: refuse it if no other active admin would remain. */
  keepAnAdmin: boolean;
}

export type ChangeResult = "applied" | "missing" | "last_admin";

export interface UserUsage {
  userId: string;
  usedBytes: number;
  savedBytes: number;
}

/** The queries behind the admin routes, the same on SQLite and Postgres. */
export interface UserStore {
  listUsers: () => Promise<User[]>;
  findUserById: (id: string) => Promise<User | undefined>;
  /** False when the username is already taken, including by a request that ran at the same time. */
  insertUser: (user: NewUser) => Promise<boolean>;
  /** The admin check, the update and the session delete run in one transaction. */
  applyUserChange: (
    id: string,
    change: UserChange,
    options: ChangeOptions,
  ) => Promise<ChangeResult>;
  /** Media bytes, trash included, and bytes saved by optimising; only users with media appear. */
  usageByUser: () => Promise<UserUsage[]>;
}

export function createUserStore(database: Database): UserStore {
  return database.dialect === "sqlite"
    ? createSqliteUserStore(database.db)
    : createPostgresUserStore(database.db);
}
