import { Type } from "typebox";
import { component } from "../api/components.js";
import { Id } from "../api/shared-schemas.js";

export const LoginBody = Type.Object({
  username: Type.String({ minLength: 1 }),
  password: Type.String({ minLength: 1 }),
  deviceName: Type.Optional(
    Type.String({ maxLength: 100, description: "Shown in the session list" }),
  ),
});

export const tokenPairComponent = component(
  "TokenPair",
  Type.Object({
    accessToken: Type.String({ description: "Bearer token, valid for 15 minutes" }),
    refreshToken: Type.String({ description: "Rotates on every use" }),
    expiresInSeconds: Type.Integer({ minimum: 1 }),
    userId: Id,
    role: Type.Union([Type.Literal("admin"), Type.Literal("user")]),
  }),
);
export const TokenPair = tokenPairComponent.ref;

export const RefreshBody = Type.Object({ refreshToken: Type.String({ minLength: 1 }) });
