import { adminErrors, ErrorResponse, notImplemented } from "../api/errors.js";
import type { RoutePlugin } from "../api/plugin.js";
import { IdParameters } from "../api/shared-schemas.js";
import { CreateUserBody, UpdateUserBody, User, UserList } from "./schemas.js";

export const userRoutes: RoutePlugin = (app, _options, done) => {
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
    (_request, reply) => notImplemented(reply),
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
    (_request, reply) => notImplemented(reply),
  );

  app.patch(
    "/admin/users/:id",
    {
      config: { auth: "admin" },
      schema: {
        tags: ["users"],
        operationId: "updateUser",
        summary: "Disable or enable a user, reset the password or change the quota (admin only)",
        params: IdParameters,
        body: UpdateUserBody,
        response: { 200: User, 404: ErrorResponse, ...adminErrors },
      },
    },
    (_request, reply) => notImplemented(reply),
  );
  done();
};
