import type { FastifyInstance } from "fastify";
import { Type, type TSchema } from "typebox";

export interface Component<Schema extends TSchema = TSchema> {
  name: string;
  /** The schema with its `$id`; register it once with `registerComponents`. */
  schema: Schema;
  /** Use this inside routes and other schemas; the spec then holds one named component. */
  ref: ReturnType<typeof Type.Ref>;
}

/** Gives a schema a name so the OpenAPI document lists it once under `components.schemas`. */
export function component<Schema extends TSchema>(name: string, schema: Schema): Component<Schema> {
  return { name, schema: { ...schema, $id: name }, ref: Type.Ref(name) };
}

export function registerComponents(app: FastifyInstance, components: readonly Component[]): void {
  for (const { schema } of components) app.addSchema(schema);
}
