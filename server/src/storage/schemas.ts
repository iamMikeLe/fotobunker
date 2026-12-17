import { Type } from "typebox";
import { component } from "../api/components.js";
import { Bytes, Id } from "../api/shared-schemas.js";

export const storageUsageComponent = component(
  "StorageUsage",
  Type.Object({
    usedBytes: Bytes,
    savedBytes: Bytes,
    quotaBytes: Type.Union([Bytes, Type.Null()], { description: "Null means no limit" }),
  }),
);
export const OwnStorage = storageUsageComponent.ref;

export const userStorageUsageComponent = component(
  "UserStorageUsage",
  Type.Object({
    userId: Id,
    username: Type.String(),
    usedBytes: Bytes,
    savedBytes: Bytes,
    quotaBytes: Type.Union([Bytes, Type.Null()]),
  }),
);

export const adminStorageUsageComponent = component(
  "AdminStorageUsage",
  Type.Object({
    totalUsedBytes: Bytes,
    freeBytes: Bytes,
    users: Type.Array(userStorageUsageComponent.ref),
  }),
);
export const AdminStorage = adminStorageUsageComponent.ref;
