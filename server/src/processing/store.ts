import type { Database } from "../database/connection.js";
import type { Job, NewJob } from "../database/types.js";
import { createPostgresJobStore } from "./store.postgres.js";
import { createSqliteJobStore } from "./store.sqlite.js";

/** The `jobs` table queries the queue needs, the same on SQLite and Postgres. */
export interface JobStore {
  insert: (job: Pick<NewJob, "id" | "type" | "payload" | "runAfter">) => Promise<void>;
  find: (id: string) => Promise<Job | undefined>;
  /** Atomically takes the oldest pending job that is due, marks it running and counts the attempt. */
  claimNext: (now: Date) => Promise<Job | undefined>;
  complete: (id: string) => Promise<void>;
  /** Puts a running job back to pending to run again at `runAfter`, keeping the error. */
  reschedule: (id: string, runAfter: Date, error: string) => Promise<void>;
  /**
   * Where the jobs of these types for one media item stand: `active` when one is pending or running,
   * otherwise `failed` when the most recent one failed, otherwise `none`.
   */
  mediaJobState: (mediaId: string, types: string[]) => Promise<"active" | "failed" | "none">;
  fail: (id: string, error: string) => Promise<void>;
  /** Deletes the done jobs that were due before `cutoff`. Resolves to how many were removed. */
  removeDoneBefore: (cutoff: Date) => Promise<number>;
  /**
   * Run at startup: jobs left running by a crash go back to pending; those that already used
   * `maxAttempts` fail instead, so a job that kills the process cannot loop forever.
   */
  recoverRunning: (now: Date, maxAttempts: number) => Promise<void>;
}

export function createJobStore(database: Database): JobStore {
  return database.dialect === "sqlite"
    ? createSqliteJobStore(database.db)
    : createPostgresJobStore(database.db);
}

export const interruptedError = "Interrupted too many times by restarts";
