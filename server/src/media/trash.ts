import { cacheKeys } from "../processing/media-jobs.js";
import type { Storage } from "../storage/storage.js";
import type { LibraryStore } from "./library-store.js";

/** How long an item stays in the trash before its files are removed. */
export const trashRetentionMs = 30 * 24 * 60 * 60 * 1000;

/** Items deleted at or before this time are past the retention time. */
export function retainedSince(now: Date): Date {
  return new Date(now.getTime() - trashRetentionMs);
}

const batchSize = 100;

/**
 * Removes one item that was trashed at or before `cutoff`: the library file, the thumbnail and the
 * preview, then the row. Throws when a file cannot be deleted, and then the row stays.
 */
export async function purgeItem(
  { library, storage }: Pick<PurgeOptions, "library" | "storage">,
  item: { id: string; path: string },
  cutoff: Date,
): Promise<void> {
  const keys = cacheKeys(item.id);
  await storage.delete(item.path);
  await storage.delete(keys.thumbnail);
  await storage.delete(keys.preview);
  await library.purge(item.id, cutoff);
  // A thumbnail job that was writing while the files went can have put them back: the row it checks is gone now.
  await storage.delete(keys.thumbnail).catch(() => undefined);
  await storage.delete(keys.preview).catch(() => undefined);
}

export interface PurgeOptions {
  library: LibraryStore;
  storage: Storage;
  now: Date;
  /** Called with an item whose files could not be deleted. The error's message can hold a path. */
  onItemFailed?: (item: { id: string }, error: unknown) => void;
}

/**
 * Removes every item that has been in the trash for 30 days: the library file, the thumbnail and
 * the preview, then the row, so storage and the quota stay in step. An item whose files cannot be
 * deleted keeps its row, is skipped, and is tried again on the next run. Resolves to the number of
 * items removed.
 */
export async function purgeExpiredMedia({
  library,
  storage,
  now,
  onItemFailed,
}: PurgeOptions): Promise<number> {
  const cutoff = retainedSince(now);
  let removed = 0;
  // Items that failed stay at the front of the list, so later pages skip them instead of stopping.
  let failed = 0;
  for (;;) {
    const batch = await library.listExpired(cutoff, batchSize, failed);
    for (const item of batch) {
      try {
        await purgeItem({ library, storage }, item, cutoff);
        removed += 1;
      } catch (error) {
        failed += 1;
        onItemFailed?.(item, error);
      }
    }
    if (batch.length === 0) return removed;
  }
}

const sweepIntervalMs = 60 * 60 * 1000;

/**
 * Runs `purgeExpiredMedia` now and then every hour. A periodic sweep rather than a queued job per
 * deletion: a restore would have to cancel the job, and a sweep also catches up after downtime.
 * Returns a function that stops it and waits for a run in progress.
 */
export function startTrashSweep(
  options: Omit<PurgeOptions, "now">,
  onError: (error: unknown) => void,
): () => Promise<void> {
  let running: Promise<unknown> = Promise.resolve();
  const run = () => {
    running = purgeExpiredMedia({ ...options, now: new Date() }).catch(onError);
  };
  run();
  const timer = setInterval(run, sweepIntervalMs);
  timer.unref();
  return async () => {
    clearInterval(timer);
    await running;
  };
}
