import type { FastifyInstance } from "fastify";
import { albumComponent, albumListComponent } from "../albums/schemas.js";
import { tokenPairComponent } from "../auth/schemas.js";
import {
  gpsComponent,
  mediaCheckComponent,
  mediaItemComponent,
  mediaPageComponent,
} from "../media/schemas.js";
import { healthStatusComponent } from "../health/schemas.js";
import {
  adminSettingsComponent,
  bitrateRangeComponent,
  presetComponent,
  presetListComponent,
  presetNameComponent,
} from "../presets/schemas.js";
import {
  adminStorageUsageComponent,
  storageUsageComponent,
  userStorageUsageComponent,
} from "../storage/schemas.js";
import { roleComponent, userComponent, userListComponent } from "../users/schemas.js";
import { registerComponents } from "./components.js";
import { errorResponseComponent } from "./errors.js";

/** Every named schema reused across routes; the OpenAPI document lists each once. */
export function registerApiComponents(app: FastifyInstance): void {
  registerComponents(app, [
    errorResponseComponent,
    healthStatusComponent,
    roleComponent,
    tokenPairComponent,
    userComponent,
    presetNameComponent,
    presetComponent,
    gpsComponent,
    mediaCheckComponent,
    mediaItemComponent,
    mediaPageComponent,
    albumComponent,
    albumListComponent,
    bitrateRangeComponent,
    presetListComponent,
    adminSettingsComponent,
    storageUsageComponent,
    userStorageUsageComponent,
    adminStorageUsageComponent,
    userListComponent,
  ]);
}
