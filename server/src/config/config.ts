import { join } from "node:path";

export interface Config {
  /** The address people and the app use to reach the server, without a trailing slash. */
  publicUrl: string;
  dataDirectory: string;
  /** A `postgres://` URL, or the path of the SQLite file. */
  databaseUrl: string;
  /** Both are set, or neither. They create the first admin on a first start with no users and are ignored afterwards. */
  admin: { username: string; password: string } | undefined;
  host: string;
  port: number;
  uploadLimitBytes: number;
}

/** Thrown when an environment variable is missing or wrong; the message names the variable. */
export class ConfigError extends Error {}

type Environment = Record<string, string | undefined>;

const defaultUploadLimitBytes = 4 * 1024 ** 3;

function read(environment: Environment, name: string): string | undefined {
  const value = environment[name]?.trim();
  return value === undefined || value === "" ? undefined : value;
}

function readRequired(environment: Environment, name: string): string {
  const value = read(environment, name);
  if (value === undefined) throw new ConfigError(`${name} is required but not set`);
  return value;
}

function readInteger(environment: Environment, name: string, fallback: number, max: number) {
  const value = read(environment, name);
  if (value === undefined) return fallback;
  const parsed = Number(value);
  if (!Number.isInteger(parsed) || parsed < 1 || parsed > max) {
    throw new ConfigError(
      `${name} must be a whole number from 1 to ${String(max)}, got "${value}"`,
    );
  }
  return parsed;
}

function readPublicUrl(environment: Environment): string {
  const value = readRequired(environment, "PUBLIC_URL");
  const parsed = URL.parse(value);
  if (parsed?.protocol !== "http:" && parsed?.protocol !== "https:") {
    throw new ConfigError(`PUBLIC_URL must be an http:// or https:// address, got "${value}"`);
  }
  if (
    parsed.username !== "" ||
    parsed.password !== "" ||
    parsed.search !== "" ||
    parsed.hash !== ""
  ) {
    throw new ConfigError(
      `PUBLIC_URL must not contain credentials, a query or a fragment, got "${value}"`,
    );
  }
  return value.replace(/\/+$/, "");
}

function readAdmin(environment: Environment): Config["admin"] {
  const username = read(environment, "ADMIN_USERNAME");
  const password = read(environment, "ADMIN_PASSWORD");
  if (username === undefined && password === undefined) return undefined;
  if (username === undefined)
    throw new ConfigError("ADMIN_USERNAME is required when ADMIN_PASSWORD is set");
  if (password === undefined)
    throw new ConfigError("ADMIN_PASSWORD is required when ADMIN_USERNAME is set");
  return { username, password };
}

/** Reads and checks the settings; throws a `ConfigError` for the first bad or missing one. */
export function loadConfig(environment: Environment): Config {
  const dataDirectory = read(environment, "DATA_DIR") ?? "/data";
  return {
    publicUrl: readPublicUrl(environment),
    dataDirectory,
    databaseUrl: read(environment, "DATABASE_URL") ?? join(dataDirectory, "fotobunker.db"),
    admin: readAdmin(environment),
    host: read(environment, "HOST") ?? "0.0.0.0",
    port: readInteger(environment, "PORT", 3000, 65535),
    uploadLimitBytes: readInteger(
      environment,
      "UPLOAD_LIMIT_BYTES",
      defaultUploadLimitBytes,
      Number.MAX_SAFE_INTEGER,
    ),
  };
}
