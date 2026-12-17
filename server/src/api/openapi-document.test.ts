import { describe, expect, it } from "vitest";
import { refineOpenapiDocument } from "./openapi-document.js";

const role = { type: "string", enum: ["admin", "user"] };

function documentWith(properties: Record<string, unknown>, operationId = "createThing") {
  return {
    components: {
      schemas: { Role: role, PresetName: { type: "string", enum: ["a"] }, Gps: { type: "object" } },
    },
    paths: {
      "/things": {
        post: {
          operationId,
          requestBody: { content: { "application/json": { schema: { properties } } } },
        },
      },
    },
  };
}

function properties(document: ReturnType<typeof documentWith>): unknown {
  return document.paths["/things"].post.requestBody.content["application/json"].schema.properties;
}

describe("refineOpenapiDocument", () => {
  it("turns a property equal to an allowlisted component into a $ref and strips -head", () => {
    const document = documentWith({ role: { ...role } }, "getUploadOffset-head");
    refineOpenapiDocument(document);
    expect(properties(document)).toEqual({ role: { $ref: "#/components/schemas/Role" } });
    expect(document.paths["/things"].post.operationId).toBe("getUploadOffset");
  });

  it("keeps a property that differs from the component inline", () => {
    const withDescription = { ...role, description: "Extra" };
    const uuid = { type: "string", format: "uuid" };
    const document = documentWith({ role: withDescription, id: uuid });
    refineOpenapiDocument(document);
    expect(properties(document)).toEqual({ role: withDescription, id: uuid });
  });

  it("keeps a property equal to a component that is not allowlisted inline", () => {
    const document = documentWith({ position: { type: "object" } });
    refineOpenapiDocument(document);
    expect(properties(document)).toEqual({ position: { type: "object" } });
  });
});
