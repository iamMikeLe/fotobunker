import { Type } from "typebox";
import { component } from "../api/components.js";
import { Bytes, Id, Timestamp } from "../api/shared-schemas.js";

const Role = Type.Union([Type.Literal("admin"), Type.Literal("user")]);

export const userComponent = component(
  "User",
  Type.Object({
    id: Id,
    username: Type.String(),
    role: Role,
    quotaBytes: Type.Union([Bytes, Type.Null()], { description: "Null means no limit" }),
    createdAt: Timestamp,
    disabledAt: Type.Union([Timestamp, Type.Null()]),
  }),
);
export const User = userComponent.ref;

export const UserList = Type.Object({ users: Type.Array(User) });

export const CreateUserBody = Type.Object({
  username: Type.String({ minLength: 1, maxLength: 64 }),
  password: Type.String({ minLength: 8 }),
  role: Type.Optional(Role),
  quotaBytes: Type.Optional(Type.Union([Bytes, Type.Null()])),
});

export const UpdateUserBody = Type.Object({
  disabled: Type.Optional(Type.Boolean()),
  password: Type.Optional(
    Type.String({ minLength: 8, description: "Resets the password and revokes sessions" }),
  ),
  quotaBytes: Type.Optional(Type.Union([Bytes, Type.Null()])),
});
