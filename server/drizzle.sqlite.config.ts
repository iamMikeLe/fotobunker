import { defineConfig } from "drizzle-kit";

// npm --prefix server exec drizzle-kit generate -- --config drizzle.sqlite.config.ts
export default defineConfig({
  dialect: "sqlite",
  schema: "./src/database/schema.sqlite.ts",
  out: "./src/database/migrations/sqlite",
});
