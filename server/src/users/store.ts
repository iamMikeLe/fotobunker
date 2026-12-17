import type { Database } from "../database/connection.js";
import type { NewUser, User } from "../database/types.js";
import { createPostgresUserStore } from "./store.postgres.js";
import { createSqliteUserStore } from "./store.sqlite.js";

/** What an admin can change on a user; the username is not here because it never changes. */
export type UserChange = Partial<Pick<User, "passwordHash" | "role" | "quotaBytes" | "disabledAt">>;

export interface UserUsage {
  userId: string;
  usedBytes: number;
  savedBytes: number;
}

/** The queries behind the admin routes, the same on SQLite and Postgres. */
export interface UserStore {
  listUsers: () => Promise<User[]>;
  findUserById: (id: string) => Promise<User | undefined>;
  findUserByUsername: (username: string) => Promise<User | undefined>;
  insertUser: (user: NewUser) => Promise<void>;
  updateUser: (id: string, change: UserChange) => Promise<void>;
  /** Admins that are not disabled. */
  countActiveAdmins: () => Promise<number>;
  deleteSessionsOfUser: (userId: string) => Promise<void>;
  /** Media bytes, trash included, and bytes saved by optimising; only users with media appear. */
  usageByUser: () => Promise<UserUsage[]>;
}

export function createUserStore(database: Database): UserStore {
  return database.dialect === "sqlite"
    ? createSqliteUserStore(database.db)
    : createPostgresUserStore(database.db);
}
