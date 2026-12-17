import type { FastifyPluginCallbackTypebox } from "@fastify/type-provider-typebox";

/** A route plugin whose handlers get types from the TypeBox schemas. */
export type RoutePlugin = FastifyPluginCallbackTypebox;
