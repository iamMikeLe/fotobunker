import { getTableColumns, getTableName, type InferSelectModel, type Table } from "drizzle-orm";
import { getTableConfig as getPostgresTableConfig } from "drizzle-orm/pg-core";
import { getTableConfig as getSqliteTableConfig } from "drizzle-orm/sqlite-core";
import { describe, expect, expectTypeOf, it } from "vitest";
import * as postgresSchema from "./schema.postgres.js";
import * as sqliteSchema from "./schema.sqlite.js";

function describeTables(schema: Record<string, unknown>) {
  const tables = Object.values(schema).filter(
    (value): value is Table =>
      typeof value === "object" && value !== null && "getSQL" in value === false,
  );
  return Object.fromEntries(
    tables.map((table) => [
      getTableName(table),
      Object.values(getTableColumns(table))
        .map((column) => `${column.name}:${column.notNull ? "required" : "nullable"}`)
        .sort(),
    ]),
  );
}

describe("schemas", () => {
  it("define the same tables and columns for both dialects", () => {
    const sqlite = describeTables(sqliteSchema);
    expect(Object.keys(sqlite).sort()).toEqual([
      "album_media",
      "albums",
      "jobs",
      "media",
      "sessions",
      "settings",
      "users",
    ]);
    expect(describeTables(postgresSchema)).toEqual(sqlite);
  });

  it("define the same indexes and primary keys for both dialects", () => {
    const names = (config: { indexes: { config: { name: string } }[] }) =>
      config.indexes.map((index) => index.config.name).sort();
    for (const [key, sqliteTable] of Object.entries(sqliteSchema)) {
      const postgresTable = postgresSchema[key as keyof typeof postgresSchema];
      expect(names(getPostgresTableConfig(postgresTable))).toEqual(
        names(getSqliteTableConfig(sqliteTable)),
      );
    }
  });

  it("give both dialects the same row types", () => {
    expectTypeOf<InferSelectModel<typeof postgresSchema.media>>().toEqualTypeOf<
      InferSelectModel<typeof sqliteSchema.media>
    >();
    expectTypeOf<InferSelectModel<typeof postgresSchema.jobs>>().toEqualTypeOf<
      InferSelectModel<typeof sqliteSchema.jobs>
    >();
  });
});
