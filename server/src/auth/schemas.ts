import { Type } from "typebox";
import { component } from "../api/components.js";
import { Id } from "../api/shared-schemas.js";
import { Role } from "../users/schemas.js";
import { maximumPasswordLength } from "./password-limits.js";

// Request bodies use plain schemas; the title names the generated client type.
export const LoginBody = Type.Object(
  {
    username: Type.String({ minLength: 1, maxLength: 64 }),
    password: Type.String({ minLength: 1, maxLength: maximumPasswordLength }),
    deviceName: Type.Optional(
      Type.String({ maxLength: 100, description: "Shown in the session list" }),
    ),
  },
  { title: "LoginRequest" },
);

export const tokenPairComponent = component(
  "TokenPair",
  Type.Object({
    accessToken: Type.String({ description: "Bearer token, valid for 15 minutes" }),
    refreshToken: Type.String({ description: "Rotates on every use" }),
    expiresInSeconds: Type.Integer({ minimum: 1 }),
    userId: Id,
    role: Role,
  }),
);
export const TokenPair = tokenPairComponent.ref;

export const RefreshBody = Type.Object(
  { refreshToken: Type.String({ minLength: 1 }) },
  { title: "RefreshRequest" },
);
export const LogoutBody = Type.Object(
  { refreshToken: Type.String({ minLength: 1 }) },
  { title: "LogoutRequest" },
);
