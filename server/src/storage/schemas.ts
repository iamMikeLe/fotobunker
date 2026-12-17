import { Type } from "typebox";
import { Bytes, Id } from "../api/shared-schemas.js";

export const OwnStorage = Type.Object({
  usedBytes: Bytes,
  savedBytes: Bytes,
  quotaBytes: Type.Union([Bytes, Type.Null()], { description: "Null means no limit" }),
});

export const AdminStorage = Type.Object({
  totalUsedBytes: Bytes,
  freeBytes: Bytes,
  users: Type.Array(
    Type.Object({
      userId: Id,
      username: Type.String(),
      usedBytes: Bytes,
      savedBytes: Bytes,
      quotaBytes: Type.Union([Bytes, Type.Null()]),
    }),
  ),
});
