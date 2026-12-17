import type { RoutePlugin } from "../api/plugin.js";
import { ErrorResponse, authenticatedErrors, notImplemented } from "../api/errors.js";
import { NoContent } from "../api/shared-schemas.js";
import { LoginBody, RefreshBody, TokenPair } from "./schemas.js";

export const authRoutes: RoutePlugin = (app, _options, done) => {
  app.post(
    "/auth/login",
    {
      schema: {
        tags: ["auth"],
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
    (_request, reply) => notImplemented(reply),
  );

  app.post(
    "/auth/refresh",
    {
      schema: {
        tags: ["auth"],
        summary: "Rotate the refresh token and get a new access token",
        security: [],
        body: RefreshBody,
        response: { 200: TokenPair, 400: ErrorResponse, 401: ErrorResponse, 501: ErrorResponse },
      },
    },
    (_request, reply) => notImplemented(reply),
  );

  app.post(
    "/auth/logout",
    {
      schema: {
        tags: ["auth"],
        summary: "Revoke the refresh token",
        body: RefreshBody,
        response: { 204: NoContent, ...authenticatedErrors },
      },
    },
    (_request, reply) => notImplemented(reply),
  );
  done();
};
