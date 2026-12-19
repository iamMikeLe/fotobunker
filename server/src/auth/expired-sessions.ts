import type { AuthStore } from "./store.js";

const sweepIntervalMs = 60 * 60 * 1000;

/**
 * Deletes the expired sessions now and then every hour, so a phone that never comes back does not
 * leave its session behind. One `DELETE` by expiry: the table holds a row per signed-in phone, so a
 * scan of it needs no index on `expires_at`. A session that was refreshed just before has a later
 * expiry and stays. Returns a function that stops it and waits for a run in progress.
 */
export function startSessionSweep(
  store: AuthStore,
  onError: (error: unknown) => void,
  now: () => Date = () => new Date(),
): () => Promise<void> {
  let running: Promise<unknown> = Promise.resolve();
  // In an async function, so a store that throws before it returns a promise is caught too.
  const run = () => {
    running = (async () => {
      await store.deleteExpiredSessions(now());
    })().catch(onError);
  };
  run();
  const timer = setInterval(run, sweepIntervalMs);
  timer.unref();
  return async () => {
    clearInterval(timer);
    await running;
  };
}
