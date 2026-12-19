import { Type } from "typebox";
import { component } from "../api/components.js";
import { Bytes, Id, Timestamp } from "../api/shared-schemas.js";
import { maximumPasswordLength, minimumPasswordLength } from "../auth/password-limits.js";

// Requests use the plain schema; responses use the named reference.
const RoleSchema = Type.Union([Type.Literal("admin"), Type.Literal("user")]);
export const roleComponent = component("Role", RoleSchema);
export const Role = roleComponent.ref;

export const userComponent = component(
  "User",
  Type.Object({
    id: Id,
    username: Type.String(),
    role: Role,
    quotaBytes: Type.Union([Bytes, Type.Null()], { description: "Null means no limit" }),
    createdAt: Timestamp,
    disabledAt: Type.Union([Timestamp, Type.Null()]),
    removedAt: Type.Union([Timestamp, Type.Null()], {
      description: "When an admin removed the user; null for a user who is not in the bin",
    }),
    deletesAt: Type.Union([Timestamp, Type.Null()], {
      description:
        "When the user and their files are deleted for good unless restored first; null for a user who is not in the bin",
    }),
  }),
);
export const User = userComponent.ref;

export const userListComponent = component("UserList", Type.Object({ users: Type.Array(User) }));
export const UserList = userListComponent.ref;

/** Lowercase letters, digits, dot, underscore and hyphen; starts with a letter or digit, never ends with a dot. */
export const usernamePattern = "^[a-z0-9]([a-z0-9._-]{0,62}[a-z0-9_-])?$";
export const UsernameSchema = Type.String({
  pattern: usernamePattern,
  minLength: 1,
  maxLength: 64,
});

export const CreateUserBody = Type.Object(
  {
    username: UsernameSchema,
    password: Type.String({
      minLength: minimumPasswordLength,
      maxLength: maximumPasswordLength,
    }),
    role: Type.Optional(RoleSchema),
    quotaBytes: Type.Optional(Type.Union([Bytes, Type.Null()])),
  },
  { title: "CreateUserRequest" },
);

export const UpdateUserBody = Type.Object(
  {
    disabled: Type.Optional(Type.Boolean({ description: "Disabling revokes the user's sessions" })),
    password: Type.Optional(
      Type.String({
        minLength: minimumPasswordLength,
        maxLength: maximumPasswordLength,
        description: "Resets the password and revokes sessions",
      }),
    ),
    role: Type.Optional(RoleSchema),
    quotaBytes: Type.Optional(Type.Union([Bytes, Type.Null()])),
  },
  { title: "UpdateUserRequest" },
);
