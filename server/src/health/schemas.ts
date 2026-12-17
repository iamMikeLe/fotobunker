import { Type } from "typebox";
import { component } from "../api/components.js";

export const healthStatusComponent = component(
  "HealthStatus",
  Type.Object({ status: Type.Literal("ok") }),
);
export const HealthResponse = healthStatusComponent.ref;
