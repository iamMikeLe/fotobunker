import swagger from "@fastify/swagger";
import type { FastifyInstance } from "fastify";
import { Type } from "typebox";
import { refineOpenapiDocument } from "./openapi-document.js";

export function registerOpenapi(app: FastifyInstance): void {
  app.register(swagger, {
    // Name each component after its `$id` (`MediaItem`) instead of the default `def-0`.
    refResolver: {
      buildLocalReference: (json, _baseUri, _fragment, index) =>
        typeof json.$id === "string" ? json.$id : `def-${String(index)}`,
    },
    transformObject: (input) =>
      "openapiObject" in input ? refineOpenapiDocument(input.openapiObject) : input.swaggerObject,
    openapi: {
      openapi: "3.1.0",
      info: {
        title: "Fotobunker API",
        description: "Self-hosted photo and video library",
        version: "1.0.0",
        license: { name: "AGPL-3.0-only", identifier: "AGPL-3.0-only" },
      },
      servers: [{ url: "http://localhost:3000", description: "Local development" }],
      security: [{ bearerAuth: [] }],
      components: {
        securitySchemes: { bearerAuth: { type: "http", scheme: "bearer" } },
      },
    },
  });
}

export const openapiRoutes = (app: FastifyInstance): void => {
  app.get(
    "/openapi.json",
    {
      config: { auth: "public" },
      schema: {
        hide: true, // the generated client has no use for the spec itself
        summary: "API contract",
        security: [],
        response: { 200: Type.Object({}, { additionalProperties: true }) },
      },
    },
    () => app.swagger(),
  );
};
