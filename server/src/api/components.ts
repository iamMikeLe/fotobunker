import type { FastifyInstance } from "fastify";
import { Type, type Static, type TSchema, type TUnsafe } from "typebox";

export interface Component<Schema extends TSchema = TSchema> {
  /** The schema with its `$id`; register it once with `registerComponents`. */
  schema: Schema;
  /**
   * Use this in responses and in other components; the spec then holds one named component.
   * Request schemas must use the plain schema instead: Fastify's request validator cannot
   * resolve registered schemas.
   */
  ref: TUnsafe<Static<Schema>>;
}

/** Gives a schema a name so the OpenAPI document lists it once under `components.schemas`. */
export function component<Schema extends TSchema>(name: string, schema: Schema): Component<Schema> {
  return { schema: { ...schema, $id: name }, ref: Type.Unsafe<Static<Schema>>(Type.Ref(name)) };
}

export function registerComponents(app: FastifyInstance, components: readonly Component[]): void {
  for (const { schema } of components) app.addSchema(schema);
}
