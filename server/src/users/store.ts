import type { Database } from "../database/connection.js";
import type { NewUser, User } from "../database/types.js";
import { createPostgresUserStore } from "./store.postgres.js";
import { createSqliteUserStore } from "./store.sqlite.js";

/** What an admin can change on a user; the username is not here because it never changes. */
export interface UserChange {
  passwordHash?: string;
  role?: User["role"];
  quotaBytes?: number | null;
  disabled?: boolean;
}

export interface ChangeOptions {
  /** Delete the user's sessions in the same transaction. */
  revokeSessions: boolean;
  now: Date;
}

/** Whether the change could disable or demote an admin; the store then locks and checks the admins. */
export function mayRemoveAdmin(change: UserChange): boolean {
  return change.disabled === true || change.role === "user";
}

/** Whether the change takes an active admin away, judged on the row as it is inside the transaction. */
export function removesActiveAdmin(row: User, change: UserChange): boolean {
  return isActiveAdmin(row) && mayRemoveAdmin(change);
}

/** An admin who can sign in: not disabled and not in the bin. */
export function isActiveAdmin(row: User): boolean {
  return row.role === "admin" && row.disabledAt === null && row.removedAt === null;
}

/** The columns to write for a change, or undefined when it changes nothing. */
export function toColumns(row: User, change: UserChange, now: Date) {
  const columns: Partial<Pick<User, "passwordHash" | "role" | "quotaBytes" | "disabledAt">> = {};
  if (change.passwordHash !== undefined) columns.passwordHash = change.passwordHash;
  if (change.role !== undefined) columns.role = change.role;
  if (change.quotaBytes !== undefined) columns.quotaBytes = change.quotaBytes;
  if (change.disabled !== undefined)
    columns.disabledAt = change.disabled ? (row.disabledAt ?? now) : null;
  return Object.keys(columns).length > 0 ? columns : undefined;
}

export type ChangeResult = "applied" | "missing" | "last_admin" | "removed";

export type RemoveResult = "removed" | "missing" | "self" | "last_admin" | "already_removed";

/** `expired`: past the 30 days, or the final deletion has started. */
export type RestoreResult = "restored" | "missing" | "not_removed" | "expired";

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
  /** Reads the user, checks the last admin, updates and deletes sessions in one transaction. */
  applyUserChange: (
    id: string,
    change: UserChange,
    options: ChangeOptions,
  ) => Promise<ChangeResult>;
  /**
   * Puts the user in the bin and deletes their sessions in one transaction. Refuses the acting
   * admin and the last active admin; the admins are locked first, so two admins removing each
   * other at once leave one.
   */
  removeUser: (id: string, actingUserId: string, now: Date) => Promise<RemoveResult>;
  /**
   * Takes the user out of the bin and moves the deletion time of their trash forward by the time
   * spent in the bin, so the days that were left stay left. `retainedSince` is `now` minus 30 days.
   */
  restoreUser: (id: string, now: Date, retainedSince: Date) => Promise<RestoreResult>;
  /** Media bytes, trash included, and bytes saved by optimising; only users with media appear. */
  usageByUser: () => Promise<UserUsage[]>;
}

export function createUserStore(database: Database): UserStore {
  return database.dialect === "sqlite"
    ? createSqliteUserStore(database.db)
    : createPostgresUserStore(database.db);
}
