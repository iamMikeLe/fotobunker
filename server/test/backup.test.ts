import { mkdtemp, readdir, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import BetterSqlite3 from "better-sqlite3";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { runCli } from "../src/cli-commands.js";
import { backupSqliteDatabase } from "../src/database/backup.js";

let folder: string;

beforeEach(async () => {
  folder = await mkdtemp(join(tmpdir(), "fotobunker-backup-"));
});

afterEach(async () => {
  await rm(folder, { recursive: true, force: true });
});

function createDatabase(path: string): BetterSqlite3.Database {
  const database = new BetterSqlite3(path);
  database.pragma("journal_mode = WAL");
  database.exec("CREATE TABLE notes (id INTEGER PRIMARY KEY, body TEXT NOT NULL)");
  return database;
}

describe("backupSqliteDatabase", () => {
  it("copies a database that is open and being written to", async () => {
    const source = join(folder, "fotobunker.db");
    const copy = join(folder, "copy.db");
    const writer = createDatabase(source);
    const insert = writer.prepare("INSERT INTO notes (body) VALUES (?)");
    for (let index = 0; index < 500; index++) insert.run(`note ${String(index)}`);

    let written = 0;
    await backupSqliteDatabase(source, copy, () => {
      // a write while the copy is in progress; the copy may or may not include it
      if (written < 100) insert.run(`late note ${String(written++)}`);
    });
    writer.close();

    const restored = new BetterSqlite3(copy, { readonly: true });
    expect(restored.pragma("integrity_check", { simple: true })).toBe("ok");
    const row = restored.prepare("SELECT COUNT(*) AS total FROM notes").get();
    restored.close();
    expect(written).toBeGreaterThan(0);
    expect(row).toSatisfy((value: { total: number }) => value.total >= 500 && value.total <= 600);
  });

  it("refuses to overwrite an existing file and leaves it alone", async () => {
    const source = join(folder, "fotobunker.db");
    createDatabase(source).close();
    const existing = join(folder, "existing.db");
    await writeFile(existing, "keep me");
    await expect(backupSqliteDatabase(source, existing)).rejects.toThrow(/already exists/);
  });

  it("fails when the database does not exist and leaves no file behind", async () => {
    await expect(
      backupSqliteDatabase(join(folder, "missing.db"), join(folder, "copy.db")),
    ).rejects.toThrow();
    expect(await readdir(folder)).toEqual([]);
  });

  it("leaves only the finished copy next to the database", async () => {
    const source = join(folder, "fotobunker.db");
    createDatabase(source).close();
    await backupSqliteDatabase(source, join(folder, "copy.db"));
    expect((await readdir(folder)).filter((name) => name.includes("partial"))).toEqual([]);
  });
});

describe("runCli backup-db", () => {
  const environment = { PUBLIC_URL: "http://localhost:3000" };

  it("points Postgres users to pg_dump", async () => {
    const lines: string[] = [];
    const code = await runCli(
      ["backup-db", join(folder, "copy.db")],
      { ...environment, DATABASE_URL: "postgres://user:pass@localhost:5432/fotobunker" },
      (line) => lines.push(line),
    );
    expect(code).toBe(1);
    expect(lines.join("\n")).toContain("pg_dump");
  });

  it("copies the SQLite database named by DATA_DIR", async () => {
    createDatabase(join(folder, "fotobunker.db")).close();
    const copy = join(folder, "copy.db");
    const code = await runCli(["backup-db", copy], { ...environment, DATA_DIR: folder }, () => {
      // output is not what this test checks
    });
    expect(code).toBe(0);
    const restored = new BetterSqlite3(copy, { readonly: true });
    expect(restored.prepare("SELECT COUNT(*) AS total FROM notes").get()).toEqual({ total: 0 });
    restored.close();
  });

  it("prints the usage for an unknown command", async () => {
    const lines: string[] = [];
    expect(await runCli(["nope"], environment, (line) => lines.push(line))).toBe(2);
    expect(lines[0]).toContain("Usage");
  });
});
