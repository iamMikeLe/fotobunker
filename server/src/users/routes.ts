import { adminErrors, ErrorResponse } from "../api/errors.js";
import type { RoutePlugin } from "../api/plugin.js";
import { IdParameters } from "../api/shared-schemas.js";
import { signedInUser } from "../api/signed-in-user.js";
import type { User as UserRow } from "../database/types.js";
import { binRetentionMs } from "./removal.js";
import { createUserService } from "./service.js";
import { CreateUserBody, UpdateUserBody, User, UserList } from "./schemas.js";
import { createUserStore } from "./store.js";

function toResponse(user: UserRow) {
  return {
    id: user.id,
    username: user.username,
    role: user.role,
    quotaBytes: user.quotaBytes,
    createdAt: user.createdAt.toISOString(),
    disabledAt: user.disabledAt?.toISOString() ?? null,
    removedAt: user.removedAt?.toISOString() ?? null,
    deletesAt: user.removedAt
      ? new Date(user.removedAt.getTime() + binRetentionMs).toISOString()
      : null,
  };
}

export const userRoutes: RoutePlugin = (app, _options, done) => {
  const service = createUserService(createUserStore(app.database));

  app.get(
    "/admin/users",
    {
      config: { auth: "admin" },
      schema: {
        tags: ["users"],
        operationId: "listUsers",
        summary: "List users (admin only)",
        response: { 200: UserList, ...adminErrors },
      },
    },
    async () => ({ users: (await service.list()).map(toResponse) }),
  );

  app.post(
    "/admin/users",
    {
      config: { auth: "admin" },
      schema: {
        tags: ["users"],
        operationId: "createUser",
        summary: "Add a user (admin only; there is no sign-up)",
        body: CreateUserBody,
        response: { 201: User, 409: ErrorResponse, ...adminErrors },
      },
    },
    async (request, reply) => reply.code(201).send(toResponse(await service.create(request.body))),
  );

  app.patch(
    "/admin/users/:id",
    {
      config: { auth: "admin" },
      schema: {
        tags: ["users"],
        operationId: "updateUser",
        summary:
          "Disable or enable a user, reset the password, change the role or the quota (admin only)",
        description:
          "The username cannot be changed. The last active admin cannot be disabled or demoted.",
        params: IdParameters,
        body: UpdateUserBody,
        response: { 200: User, 404: ErrorResponse, 409: ErrorResponse, ...adminErrors },
      },
    },
    async (request) => toResponse(await service.update(request.params.id, request.body)),
  );

  app.delete(
    "/admin/users/:id",
    {
      config: { auth: "admin" },
      schema: {
        tags: ["users"],
        operationId: "removeUser",
        summary: "Remove a user (admin only)",
        description:
          "Signs the user out everywhere and moves them to the bin for 30 days; nothing is deleted yet. After that the user, their media, albums and uploads are deleted for good. You cannot remove yourself or the last active admin.",
        params: IdParameters,
        response: { 200: User, 404: ErrorResponse, 409: ErrorResponse, ...adminErrors },
      },
    },
    async (request) =>
      toResponse(await service.remove(request.params.id, signedInUser(request).id)),
  );

  app.post(
    "/admin/users/:id/restore",
    {
      config: { auth: "admin" },
      schema: {
        tags: ["users"],
        operationId: "restoreUser",
        summary: "Restore a removed user (admin only)",
        description:
          "Within 30 days of the removal. Their media, albums and trash come back as they were; a user who was disabled before stays disabled.",
        params: IdParameters,
        response: { 200: User, 404: ErrorResponse, 409: ErrorResponse, ...adminErrors },
      },
    },
    async (request) => toResponse(await service.restore(request.params.id)),
  );
  done();
};
