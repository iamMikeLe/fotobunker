import { cacheKeys } from "../processing/media-jobs.js";
import type { Storage } from "../storage/storage.js";
import { binCutoff } from "./removal.js";
import type { PurgeStore } from "./purge-store.js";

const batchSize = 100;
const sweepIntervalMs = 60 * 60 * 1000;

export interface PurgeOptions {
  store: PurgeStore;
  storage: Storage;
  /** Removes the user's unfinished uploads; throws when it cannot. */
  removeUploads: (userId: string) => Promise<void>;
  now: Date;
  /** Called with the user's id and the error code, never a path or a name. */
  onFailed: (userId: string, code: string | undefined) => void;
}

/**
 * Deletes one user whose 30 days are over, in steps that can be repeated after any failure. The
 * files of a batch go before its rows, so a crash leaves a row without its file and never a file
 * without its row; deleting a file that is already gone is not an error. The user row goes last,
 * and only when no media row is left. Paths come from the rows and ids, never from a name.
 */
async function purgeUser({ store, storage, removeUploads, now }: PurgeOptions, id: string) {
  if (!(await store.claim(id, binCutoff(now), now))) return false;
  await store.deleteSessions(id);
  await removeUploads(id);
  for (;;) {
    const batch = await store.listMedia(id, batchSize);
    if (batch.length === 0) break;
    for (const item of batch) {
      const keys = cacheKeys(item.id);
      await storage.delete(item.path);
      await storage.delete(keys.thumbnail);
      await storage.delete(keys.preview);
    }
    await store.deleteMedia(
      id,
      batch.map((item) => item.id),
    );
  }
  await store.deleteAlbums(id);
  return store.deleteUser(id);
}

/**
 * Deletes every user who has been in the bin for 30 days. A user whose deletion fails is reported
 * and tried again on the next run; the others go on. Resolves to the number of users deleted.
 */
export async function purgeRemovedUsers(options: PurgeOptions): Promise<number> {
  let deleted = 0;
  for (const id of await options.store.listDue(binCutoff(options.now))) {
    try {
      if (await purgeUser(options, id)) deleted += 1;
    } catch (error) {
      const code = error instanceof Error && "code" in error ? String(error.code) : undefined;
      options.onFailed(id, code);
    }
  }
  return deleted;
}

/**
 * Runs `purgeRemovedUsers` now and then every hour; a run that is still going is not started
 * twice. Returns a function that stops it and waits for a run in progress.
 */
export function startPurgeSweep(
  options: Omit<PurgeOptions, "now">,
  onError: (error: unknown) => void,
  now: () => Date = () => new Date(),
): () => Promise<void> {
  let running: Promise<unknown> | undefined;
  const run = () => {
    if (running !== undefined) return;
    running = purgeRemovedUsers({ ...options, now: now() })
      .catch(onError)
      .finally(() => {
        running = undefined;
      });
  };
  run();
  const timer = setInterval(run, sweepIntervalMs);
  timer.unref();
  return async () => {
    clearInterval(timer);
    await running;
  };
}
