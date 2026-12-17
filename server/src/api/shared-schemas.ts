import { Type } from "typebox";

export const Id = Type.String({ format: "uuid", description: "Identifier" });
export const IdParameters = Type.Object({ id: Id });
export const Timestamp = Type.String({ format: "date-time" });
export const Sha256 = Type.String({
  pattern: "^[0-9a-f]{64}$",
  description: "Lowercase hex SHA-256",
});
export const Bytes = Type.Integer({ minimum: 0 });
export const NoContent = Type.Null({ description: "No content" });
