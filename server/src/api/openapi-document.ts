import { isDeepStrictEqual } from "node:util";

type Json = Record<string, unknown>;

/** Components a request property may point at; anything else stays inline. */
const referenceableComponents = ["Role", "PresetName"] as const;

function isJson(value: unknown): value is Json {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * Final touches on the generated document:
 * - Request schemas cannot use `$ref` (Fastify's validator cannot resolve it), so a request
 *   property that repeats one of the listed components is swapped for a reference here. The client then
 *   shares one type, for example `Role`, between requests and responses.
 * - `@fastify/swagger` adds `-head` to the id of a HEAD route; the tus offset route keeps its own.
 */
export function refineOpenapiDocument<Document extends object>(document: Document): Document {
  if (!isJson(document)) return document;
  const components = isJson(document["components"]) ? document["components"] : {};
  const schemas = isJson(components["schemas"]) ? components["schemas"] : {};
  const paths = isJson(document["paths"]) ? document["paths"] : {};
  for (const pathItem of Object.values(paths)) {
    if (!isJson(pathItem)) continue;
    for (const operation of Object.values(pathItem)) {
      if (!isJson(operation)) continue;
      const id = operation["operationId"];
      if (typeof id === "string" && id.endsWith("-head")) {
        operation["operationId"] = id.slice(0, -"-head".length);
      }
      referenceNamedProperties(operation["requestBody"], schemas);
    }
  }
  return document;
}

function referenceNamedProperties(requestBody: unknown, schemas: Json): void {
  if (!isJson(requestBody) || !isJson(requestBody["content"])) return;
  for (const media of Object.values(requestBody["content"])) {
    if (!isJson(media) || !isJson(media["schema"]) || !isJson(media["schema"]["properties"])) {
      continue;
    }
    const properties = media["schema"]["properties"];
    for (const [key, property] of Object.entries(properties)) {
      const name = referenceableComponents.find((candidate) =>
        isDeepStrictEqual(schemas[candidate], property),
      );
      if (name !== undefined) properties[key] = { $ref: `#/components/schemas/${name}` };
    }
  }
}
