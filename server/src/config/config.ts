import { isIP } from "node:net";
import { join } from "node:path";
import { usernamePattern } from "../users/schemas.js";

export interface Config {
  /** The address people and the app use to reach the server, without a trailing slash. */
  publicUrl: string;
  dataDirectory: string;
  /** A `postgres://` URL, or the path of the SQLite file. */
  databaseUrl: string;
  /** Both are set, or neither. They are required on a first start with no users, and ignored afterwards. */
  admin: { username: string; password: string } | undefined;
  /**
   * Which proxies' `X-Forwarded-For` to believe: `false`, or a list of IP addresses,
   * CIDR ranges and `loopback` / `linklocal` / `uniquelocal`. Never `true`, never a hop count.
   */
  trustProxy: false | string[];
  host: string;
  port: number;
  uploadLimitBytes: number;
  /** The least important message that is written to the log. */
  logLevel: LogLevel;
}

export const logLevels = ["fatal", "error", "warn", "info", "debug", "trace", "silent"] as const;
export type LogLevel = (typeof logLevels)[number];

/** Thrown when an environment variable is missing or wrong; the message names the variable. */
export class ConfigError extends Error {}

type Environment = Record<string, string | undefined>;

const defaultUploadLimitBytes = 4 * 1024 ** 3;

function read(environment: Environment, name: string, { trim = true } = {}) {
  const raw = environment[name];
  const value = trim ? raw?.trim() : raw;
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
  const username = read(environment, "ADMIN_USERNAME")?.toLowerCase();
  // The password is kept exactly as written, spaces included.
  const password = read(environment, "ADMIN_PASSWORD", { trim: false });
  if (username === undefined && password === undefined) return undefined;
  if (username === undefined)
    throw new ConfigError("ADMIN_USERNAME is required when ADMIN_PASSWORD is set");
  if (password === undefined)
    throw new ConfigError("ADMIN_PASSWORD is required when ADMIN_USERNAME is set");
  if (!new RegExp(usernamePattern).test(username)) {
    throw new ConfigError(
      "ADMIN_USERNAME may use lowercase letters, digits, dots, underscores and hyphens, and must start with a letter or digit",
    );
  }
  return { username, password };
}

const proxyKeywords = new Set(["loopback", "linklocal", "uniquelocal"]);

function isTrustedProxyEntry(entry: string): boolean {
  if (proxyKeywords.has(entry)) return true;
  const [address, prefix, ...rest] = entry.split("/");
  const version = isIP(address ?? "");
  if (version === 0 || rest.length > 0) return false;
  if (prefix === undefined) return true;
  return /^\d+$/.test(prefix) && Number(prefix) <= (version === 4 ? 32 : 128);
}

function readTrustProxy(environment: Environment): Config["trustProxy"] {
  const value = read(environment, "TRUST_PROXY");
  if (value === undefined) return false;
  const entries = value.split(",").map((entry) => entry.trim());
  const bad = entries.find((entry) => !isTrustedProxyEntry(entry));
  if (bad !== undefined) {
    throw new ConfigError(
      `TRUST_PROXY must be a comma-separated list of IP addresses, CIDR ranges, loopback, linklocal or uniquelocal; got "${bad}"`,
    );
  }
  return entries;
}

function readLogLevel(environment: Environment): LogLevel {
  const value = read(environment, "LOG_LEVEL");
  if (value === undefined) return "info";
  const level = logLevels.find((candidate) => candidate === value.toLowerCase());
  if (level === undefined) {
    throw new ConfigError(`LOG_LEVEL must be one of ${logLevels.join(", ")}, got "${value}"`);
  }
  return level;
}

/** Reads and checks the settings; throws a `ConfigError` for the first bad or missing one. */
export function loadConfig(environment: Environment): Config {
  const dataDirectory = read(environment, "DATA_DIR") ?? "/data";
  return {
    publicUrl: readPublicUrl(environment),
    dataDirectory,
    databaseUrl: read(environment, "DATABASE_URL") ?? join(dataDirectory, "fotobunker.db"),
    admin: readAdmin(environment),
    trustProxy: readTrustProxy(environment),
    host: read(environment, "HOST") ?? "0.0.0.0",
    port: readInteger(environment, "PORT", 3000, 65535),
    uploadLimitBytes: readInteger(
      environment,
      "UPLOAD_LIMIT_BYTES",
      defaultUploadLimitBytes,
      Number.MAX_SAFE_INTEGER,
    ),
    logLevel: readLogLevel(environment),
  };
}
