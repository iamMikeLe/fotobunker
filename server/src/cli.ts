import { runCli } from "./cli-commands.js";
import { ConfigError } from "./config/config.js";

try {
  process.exitCode = await runCli(process.argv.slice(2), process.env, console.log);
} catch (error) {
  console.error(error instanceof ConfigError ? `Configuration error: ${error.message}` : error);
  process.exitCode = 1;
}
