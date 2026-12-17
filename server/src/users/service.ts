import { randomUUID } from "node:crypto";
import { HttpError } from "../api/errors.js";
import { hashPassword } from "../auth/passwords.js";
import type { User } from "../database/types.js";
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
}

export function createUserService(store: UserStore, now = () => new Date()): UserService {
  return {
    list: () => store.listUsers(),

    async create(request) {
      if ((await store.findUserByUsername(request.username)) !== undefined) {
        throw new HttpError(409, "That username is taken");
      }
      const user: User = {
        id: randomUUID(),
        username: request.username,
        passwordHash: await hashPassword(request.password),
        role: request.role ?? "user",
        quotaBytes: request.quotaBytes ?? null,
        createdAt: now(),
        disabledAt: null,
      };
      await store.insertUser(user);
      return user;
    },

    async update(id, request) {
      const user = await store.findUserById(id);
      if (user === undefined) throw new HttpError(404, "No such user");
      const disabling = request.disabled === true && user.disabledAt === null;
      const demoting = request.role === "user" && user.role === "admin";
      // The check and the update are separate statements; two admins removing each other at the
      // same instant could slip through, which a single-admin household server accepts.
      if (
        (disabling || demoting) &&
        user.role === "admin" &&
        user.disabledAt === null &&
        (await store.countActiveAdmins()) <= 1
      ) {
        throw new HttpError(409, "There must be at least one active admin");
      }
      const change: UserChange = {};
      if (request.role !== undefined) change.role = request.role;
      if (request.quotaBytes !== undefined) change.quotaBytes = request.quotaBytes;
      if (request.password !== undefined) {
        change.passwordHash = await hashPassword(request.password);
      }
      if (request.disabled !== undefined) {
        change.disabledAt = request.disabled ? (user.disabledAt ?? now()) : null;
      }
      if (Object.keys(change).length > 0) await store.updateUser(id, change);
      if (request.password !== undefined || request.disabled === true) {
        await store.deleteSessionsOfUser(id);
      }
      const updated = await store.findUserById(id);
      if (updated === undefined) throw new HttpError(404, "No such user");
      return updated;
    },
  };
}
