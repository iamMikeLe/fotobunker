import { randomUUID } from "node:crypto";
import { HttpError } from "../api/errors.js";
import { hashPassword } from "../auth/passwords.js";
import type { User } from "../database/types.js";
import { binCutoff } from "./removal.js";
import type { UserChange, UserStore } from "./store.js";

export interface NewUserRequest {
  username: string;
  password: string;
  role?: User["role"] | undefined;
  quotaBytes?: number | null | undefined;
}

export interface UserUpdateRequest {
  disabled?: boolean | undefined;
  password?: string | undefined;
  role?: User["role"] | undefined;
  quotaBytes?: number | null | undefined;
}

export interface UserService {
  list: () => Promise<User[]>;
  create: (request: NewUserRequest) => Promise<User>;
  update: (id: string, request: UserUpdateRequest) => Promise<User>;
  /** Puts the user in the bin for 30 days and signs them out everywhere. Nothing is deleted yet. */
  remove: (id: string, actingUserId: string) => Promise<User>;
  /** Brings a user back from the bin, with their library as it was. */
  restore: (id: string) => Promise<User>;
}

export function createUserService(store: UserStore, now = () => new Date()): UserService {
  async function reload(id: string): Promise<User> {
    const user = await store.findUserById(id);
    if (user === undefined) throw new HttpError(404, "No such user");
    return user;
  }

  return {
    list: () => store.listUsers(),

    async create(request) {
      const user: User = {
        id: randomUUID(),
        username: request.username,
        passwordHash: await hashPassword(request.password),
        role: request.role ?? "user",
        quotaBytes: request.quotaBytes ?? null,
        createdAt: now(),
        disabledAt: null,
        removedAt: null,
        purgeStartedAt: null,
      };
      // The unique username decides, so two requests for the same name cannot both succeed.
      if (!(await store.insertUser(user))) throw new HttpError(409, "That username is taken");
      return user;
    },

    async update(id, request) {
      const change: UserChange = {};
      if (request.role !== undefined) change.role = request.role;
      if (request.quotaBytes !== undefined) change.quotaBytes = request.quotaBytes;
      if (request.password !== undefined) {
        change.passwordHash = await hashPassword(request.password);
      }
      if (request.disabled !== undefined) change.disabled = request.disabled;
      const result = await store.applyUserChange(id, change, {
        revokeSessions: request.password !== undefined || request.disabled === true,
        now: now(),
      });
      if (result === "last_admin")
        throw new HttpError(409, "There must be at least one active admin");
      if (result === "missing") throw new HttpError(404, "No such user");
      if (result === "removed") throw new HttpError(409, "Restore the user before changing them");
      return reload(id);
    },

    async remove(id, actingUserId) {
      const result = await store.removeUser(id, actingUserId, now());
      if (result === "missing") throw new HttpError(404, "No such user");
      if (result === "self") throw new HttpError(409, "You cannot remove your own account");
      if (result === "last_admin")
        throw new HttpError(409, "There must be at least one active admin");
      if (result === "already_removed") throw new HttpError(409, "That user is already removed");
      return reload(id);
    },

    async restore(id) {
      const result = await store.restoreUser(id, now(), binCutoff(now()));
      if (result === "missing") throw new HttpError(404, "No such user");
      if (result === "not_removed") throw new HttpError(409, "That user is not removed");
      if (result === "expired")
        throw new HttpError(
          409,
          "That user was removed more than 30 days ago and can no longer be restored",
        );
      return reload(id);
    },
  };
}
