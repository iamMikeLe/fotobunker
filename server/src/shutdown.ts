export interface ShutdownOptions {
  /** Where the signals come from: `process`. */
  signals: { on: (signal: "SIGTERM" | "SIGINT", listener: () => void) => unknown };
  close: () => Promise<void>;
  exit: (code: number) => void;
  /** Longer than this and the close counts as failed. Keep it below the 10 seconds Docker waits. */
  timeoutMs: number;
  log: { info: (message: string) => void; error: (message: string) => void };
}

/** On SIGTERM or SIGINT: closes once, then exits 0 if that worked and 1 if it failed or ran out of time. */
export function handleShutdownSignals(options: ShutdownOptions): void {
  let closing = false;
  const shutDown = (signal: string) => {
    if (closing) return;
    closing = true;
    options.log.info(`${signal} received, shutting down`);
    const timer = setTimeout(() => {
      options.log.error("Shutting down took too long, giving up");
      options.exit(1);
    }, options.timeoutMs);
    options.close().then(
      () => {
        clearTimeout(timer);
        options.exit(0);
      },
      (error: unknown) => {
        clearTimeout(timer);
        options.log.error(
          `Shutting down failed: ${error instanceof Error ? error.message : String(error)}`,
        );
        options.exit(1);
      },
    );
  };
  options.signals.on("SIGTERM", () => {
    shutDown("SIGTERM");
  });
  options.signals.on("SIGINT", () => {
    shutDown("SIGINT");
  });
}
