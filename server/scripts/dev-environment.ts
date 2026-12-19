// Decides the settings of the development server from the environment. No side effects.
export const developmentAdmin = { username: "admin", password: "development-password" };

const loopbackHosts = new Set(["localhost", "127.0.0.1", "::1", "[::1]"]);

type Environment = Record<string, string | undefined>;

function isSet(value: string | undefined): boolean {
  return value !== undefined && value.trim() !== "";
}

function isLocalUrl(value: string): boolean {
  try {
    return loopbackHosts.has(new URL(value).hostname);
  } catch {
    return false;
  }
}

/**
 * Whether the development admin may be added: only in a data folder the script created itself, with
 * no `DATABASE_URL`, a local `HOST` and `PUBLIC_URL`, and no `ADMIN_USERNAME` or `ADMIN_PASSWORD`.
 * `environment` is the environment after the defaults for `HOST` and `PUBLIC_URL` are filled in.
 */
export function shouldAddDevelopmentAdmin(
  environment: Environment,
  createdTemporaryDirectory: boolean,
): boolean {
  const { HOST, PUBLIC_URL, DATABASE_URL, ADMIN_USERNAME, ADMIN_PASSWORD } = environment;
  return (
    createdTemporaryDirectory &&
    !isSet(DATABASE_URL) &&
    !isSet(ADMIN_USERNAME) &&
    !isSet(ADMIN_PASSWORD) &&
    HOST !== undefined &&
    loopbackHosts.has(HOST.trim()) &&
    PUBLIC_URL !== undefined &&
    isLocalUrl(PUBLIC_URL.trim())
  );
}
