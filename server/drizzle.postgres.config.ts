import { defineConfig } from "drizzle-kit";

// npm --prefix server exec drizzle-kit generate -- --config drizzle.postgres.config.ts
export default defineConfig({
  dialect: "postgresql",
  schema: "./src/database/schema.postgres.ts",
  out: "./src/database/migrations/postgres",
});
