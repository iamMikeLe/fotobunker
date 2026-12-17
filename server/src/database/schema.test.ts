import { getTableColumns, getTableName, is, Table, type InferSelectModel } from "drizzle-orm";
import { getTableConfig as getPostgresTableConfig } from "drizzle-orm/pg-core";
import { getTableConfig as getSqliteTableConfig } from "drizzle-orm/sqlite-core";
import { describe, expect, expectTypeOf, it } from "vitest";
import * as postgresSchema from "./schema.postgres.js";
import * as sqliteSchema from "./schema.sqlite.js";

function describeTables(schema: Record<string, unknown>) {
  const tables = Object.values(schema).filter((value): value is Table => is(value, Table));
  return Object.fromEntries(
    tables.map((table) => [
      getTableName(table),
      Object.values(getTableColumns(table))
        .map((column) => `${column.name}:${column.notNull ? "required" : "nullable"}`)
        .sort(),
    ]),
  );
}

const tablePairs = [
  ["users", sqliteSchema.users, postgresSchema.users],
  ["sessions", sqliteSchema.sessions, postgresSchema.sessions],
  ["media", sqliteSchema.media, postgresSchema.media],
  ["albums", sqliteSchema.albums, postgresSchema.albums],
  ["album_media", sqliteSchema.albumMedia, postgresSchema.albumMedia],
  ["jobs", sqliteSchema.jobs, postgresSchema.jobs],
  ["settings", sqliteSchema.settings, postgresSchema.settings],
] as const;

interface KeyConfig {
  indexes: { config: { name?: string; unique: boolean; columns: unknown[] } }[];
  primaryKeys: { columns: { name: string }[] }[];
  columns: { name: string; primary: boolean; isUnique: boolean }[];
}

function columnName(column: unknown): string {
  // Plain columns (SQLite) and indexed columns (Postgres) have a name; `sql` expressions do not
  if (typeof column === "object" && column !== null && "name" in column) {
    return typeof column.name === "string" ? column.name : "expression";
  }
  return "expression";
}

// Index columns, uniqueness and primary keys (single and composite), without dialect details.
function describeKeys(config: KeyConfig) {
  const indexes = config.indexes.map(({ config: index }) => ({
    name: index.name ?? "",
    unique: index.unique,
    columns: index.columns.map((column) => columnName(column)),
  }));
  return {
    indexes: indexes.sort((a, b) => a.name.localeCompare(b.name)),
    primaryKeys: config.primaryKeys.map((key) => key.columns.map((column) => column.name)),
    uniqueColumns: config.columns.filter((column) => column.isUnique).map((column) => column.name),
    primaryColumns: config.columns.filter((column) => column.primary).map((column) => column.name),
  };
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
    for (const [name, sqliteTable, postgresTable] of tablePairs) {
      expect(describeKeys(getPostgresTableConfig(postgresTable)), name).toEqual(
        describeKeys(getSqliteTableConfig(sqliteTable)),
      );
    }
  });

  it("give both dialects the same row types", () => {
    expectTypeOf<InferSelectModel<typeof postgresSchema.users>>().toEqualTypeOf<
      InferSelectModel<typeof sqliteSchema.users>
    >();
    expectTypeOf<InferSelectModel<typeof postgresSchema.sessions>>().toEqualTypeOf<
      InferSelectModel<typeof sqliteSchema.sessions>
    >();
    expectTypeOf<InferSelectModel<typeof postgresSchema.media>>().toEqualTypeOf<
      InferSelectModel<typeof sqliteSchema.media>
    >();
    expectTypeOf<InferSelectModel<typeof postgresSchema.albums>>().toEqualTypeOf<
      InferSelectModel<typeof sqliteSchema.albums>
    >();
    expectTypeOf<InferSelectModel<typeof postgresSchema.albumMedia>>().toEqualTypeOf<
      InferSelectModel<typeof sqliteSchema.albumMedia>
    >();
    expectTypeOf<InferSelectModel<typeof postgresSchema.jobs>>().toEqualTypeOf<
      InferSelectModel<typeof sqliteSchema.jobs>
    >();
    expectTypeOf<InferSelectModel<typeof postgresSchema.settings>>().toEqualTypeOf<
      InferSelectModel<typeof sqliteSchema.settings>
    >();
  });
});
