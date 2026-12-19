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
  /** Checked between items: when it answers true the run stops and the next one continues. */
  shouldStop?: () => boolean;
}

function codeOf(error: unknown): string | undefined {
  return error instanceof Error && "code" in error ? String(error.code) : undefined;
}

/** Deletes the files of one item. Throws when one cannot be deleted. */
async function deleteFiles(storage: Storage, item: { id: string; path: string }) {
  const keys = cacheKeys(item.id);
  await storage.delete(item.path);
  await storage.delete(keys.thumbnail);
  await storage.delete(keys.preview);
}

const maximumFolderDepth = 6;

/**
 * Removes the empty folders below `key`, deepest first, and `key` itself if it ends up empty. Only
 * `rmdir`: a file keeps its folder, a symlink is not followed, and nothing outside the tree is
 * touched. Resolves to false when `shouldStop` ended it.
 */
async function removeEmptyTree(
  storage: Storage,
  key: string,
  report: (error: unknown) => void,
  shouldStop: (() => boolean) | undefined,
  depth = 0,
): Promise<boolean> {
  if (shouldStop?.()) return false;
  if (depth < maximumFolderDepth) {
    for (const name of (await storage.listFolders?.(key).catch(() => [])) ?? []) {
      if (!(await removeEmptyTree(storage, `${key}/${name}`, report, shouldStop, depth + 1))) {
        return false;
      }
    }
  }
  if (shouldStop?.()) return false;
  await storage.removeEmptyFolder?.(key).catch(report);
  return true;
}

/**
 * Deletes one user whose 30 days are over, in steps that can be repeated after any failure. The
 * files of a batch go before its rows, so a crash leaves a row without its file and never a file
 * without its row; deleting a file that is already gone is not an error. A file that cannot be
 * deleted keeps its row and the user row, and the other files go on. After the rows, the cache
 * files are deleted once more: a thumbnail job that was writing meanwhile may have put them back.
 * Each item's cache folder goes with its files; the person's library folders go last, found on
 * disk, before the user row, so a new user with the same name cannot appear while they are
 * removed. The user row goes last, and only when no media row is left. Paths come
 * from the rows and ids, never from a name. Resolves to false when it stopped or something is left.
 */
async function purgeUser(
  options: PurgeOptions,
  { id, username }: { id: string; username: string },
): Promise<boolean> {
  const { store, storage, removeUploads, now, onFailed, shouldStop } = options;
  if (!(await store.claim(id, binCutoff(now), now))) return false;
  await store.deleteSessions(id);
  await removeUploads(id);
  const report = (error: unknown) => {
    onFailed(id, codeOf(error));
  };
  const failed = new Set<string>();
  let firstCode: string | undefined;
  for (;;) {
    if (shouldStop?.()) return false;
    // Files that failed stay in the list, so ask for as many more.
    const listed = await store.listMedia(id, batchSize + failed.size);
    const batch = listed.filter((item) => !failed.has(item.id));
    if (batch.length === 0) break;
    const deleted: typeof batch = [];
    for (const item of batch) {
      if (shouldStop?.()) return false;
      try {
        await deleteFiles(storage, item);
        deleted.push(item);
      } catch (error) {
        failed.add(item.id);
        firstCode ??= codeOf(error);
      }
    }
    if (deleted.length > 0) {
      await store.deleteMedia(
        id,
        deleted.map((item) => item.id),
      );
      for (const item of deleted) {
        const keys = cacheKeys(item.id);
        await storage.delete(keys.thumbnail).catch(report);
        await storage.delete(keys.preview).catch(report);
        await storage.removeEmptyFolder?.(`cache/${item.id}`).catch(report);
      }
    }
  }
  if (failed.size > 0) {
    onFailed(id, firstCode);
    return false;
  }
  await store.deleteAlbums(id);
  // The person's own folders, from what is on disk, so those of an interrupted run go too.
  if (!(await removeEmptyTree(storage, `library/${username}`, report, shouldStop))) return false;
  return store.deleteUser(id);
}

/**
 * Deletes every user who has been in the bin for 30 days. A user whose deletion fails is reported
 * and tried again on the next run; the others go on. Resolves to the number of users deleted.
 */
export async function purgeRemovedUsers(options: PurgeOptions): Promise<number> {
  let deleted = 0;
  for (const user of await options.store.listDue(binCutoff(options.now))) {
    if (options.shouldStop?.()) break;
    try {
      if (await purgeUser(options, user)) deleted += 1;
    } catch (error) {
      options.onFailed(user.id, codeOf(error));
    }
  }
  return deleted;
}

/**
 * Runs `purgeRemovedUsers` now and then every hour; a run that is still going is not started
 * twice. Returns a function that stops it: a run in progress ends at its next item or folder, and
 * the next start continues.
 */
export function startPurgeSweep(
  options: Omit<PurgeOptions, "now" | "shouldStop">,
  onError: (error: unknown) => void,
  now: () => Date = () => new Date(),
): () => Promise<void> {
  let running: Promise<unknown> | undefined;
  let stopping = false;
  const run = () => {
    if (running !== undefined || stopping) return;
    running = purgeRemovedUsers({ ...options, now: now(), shouldStop: () => stopping })
      .catch(onError)
      .finally(() => {
        running = undefined;
      });
  };
  run();
  const timer = setInterval(run, sweepIntervalMs);
  timer.unref();
  return async () => {
    stopping = true;
    clearInterval(timer);
    await running;
  };
}
