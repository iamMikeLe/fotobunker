import { TypeBoxValidatorCompiler, type TypeBoxTypeProvider } from "@fastify/type-provider-typebox";
import Fastify from "fastify";
import { albumRoutes } from "./albums/routes.js";
import { registerApiComponents } from "./api/register-components.js";
import { registerErrorHandling } from "./api/errors.js";
import { openapiRoutes, registerOpenapi } from "./api/openapi.js";
import { authRoutes } from "./auth/routes.js";
import { healthRoutes } from "./health/routes.js";
import { mediaRoutes } from "./media/routes.js";
import { presetRoutes } from "./presets/routes.js";
import { storageRoutes } from "./storage/routes.js";
import { uploadRoutes } from "./uploads/routes.js";
import { userRoutes } from "./users/routes.js";

export function buildApp() {
  const app = Fastify({ logger: false }).withTypeProvider<TypeBoxTypeProvider>();
  app.setValidatorCompiler(TypeBoxValidatorCompiler);

  registerErrorHandling(app);

  registerOpenapi(app);
  registerApiComponents(app);
  app.register(
    (api, _options, done) => {
      api.register(healthRoutes);
      api.register(openapiRoutes);
      api.register(authRoutes);
      api.register(userRoutes);
      api.register(uploadRoutes);
      api.register(mediaRoutes);
      api.register(albumRoutes);
      api.register(presetRoutes);
      api.register(storageRoutes);
      done();
    },
    { prefix: "/api/v1" },
  );
  return app;
}
