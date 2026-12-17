import type { FastifyPluginAsyncTypebox } from "@fastify/type-provider-typebox";
import { ErrorResponse, HttpError, authenticatedErrors } from "../api/errors.js";
import { NoContent } from "../api/shared-schemas.js";
import { loginRateLimit } from "./rate-limit.js";
import { LoginBody, LogoutBody, RefreshBody, TokenPair } from "./schemas.js";

const unknownDeviceName = "Unknown device";

export const authRoutes: FastifyPluginAsyncTypebox = async (app) => {
  const limit = await loginRateLimit(app);

  app.post(
    "/auth/login",
    {
      config: { auth: "public" },
      preHandler: limit,
      schema: {
        tags: ["auth"],
        operationId: "login",
        summary: "Sign in with username and password",
        security: [],
        body: LoginBody,
        response: {
          200: TokenPair,
          400: ErrorResponse,
          401: ErrorResponse,
          429: ErrorResponse,
          501: ErrorResponse,
        },
      },
    },
    async (request) => {
      const { username, password, deviceName } = request.body;
      const tokens = await app.auth.login(username, password, deviceName ?? unknownDeviceName);
      if (tokens === undefined) throw new HttpError(401, "Wrong username or password");
      return tokens;
    },
  );

  app.post(
    "/auth/refresh",
    {
      config: { auth: "public" },
      schema: {
        tags: ["auth"],
        operationId: "refreshSession",
        summary: "Rotate the refresh token and get a new access token",
        security: [],
        body: RefreshBody,
        response: { 200: TokenPair, 400: ErrorResponse, 401: ErrorResponse, 501: ErrorResponse },
      },
    },
    async (request) => {
      const tokens = await app.auth.refresh(request.body.refreshToken);
      if (tokens === undefined) throw new HttpError(401, "Sign in again");
      return tokens;
    },
  );

  app.post(
    "/auth/logout",
    {
      schema: {
        tags: ["auth"],
        operationId: "logout",
        summary: "Revoke the refresh token",
        body: LogoutBody,
        response: { 204: NoContent, ...authenticatedErrors },
      },
    },
    async (request, reply) => {
      if (request.auth === undefined) throw new HttpError(401, "Sign in to continue");
      await app.auth.logout(
        request.auth.user.id,
        request.auth.sessionId,
        request.body.refreshToken,
      );
      return reply.code(204).send(null);
    },
  );
};
