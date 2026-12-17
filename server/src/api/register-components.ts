import type { FastifyInstance } from "fastify";
import { albumComponent } from "../albums/schemas.js";
import { tokenPairComponent } from "../auth/schemas.js";
import { mediaItemComponent, mediaPageComponent } from "../media/schemas.js";
import { presetComponent, presetNameComponent } from "../presets/schemas.js";
import { userComponent } from "../users/schemas.js";
import { registerComponents } from "./components.js";
import { errorResponseComponent } from "./errors.js";

/** Every named schema reused across routes; the OpenAPI document lists each once. */
export function registerApiComponents(app: FastifyInstance): void {
  registerComponents(app, [
    errorResponseComponent,
    tokenPairComponent,
    userComponent,
    presetNameComponent,
    presetComponent,
    mediaItemComponent,
    mediaPageComponent,
    albumComponent,
  ]);
}
