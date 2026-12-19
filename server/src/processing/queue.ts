import { randomUUID } from "node:crypto";
import type { Database } from "../database/connection.js";
import type { Job, JobPayload } from "../database/types.js";
import { describeJobFailure } from "./job-failure.js";
import { decideRetry, defaultRetryPolicy, type RetryPolicy } from "./retry.js";
import { createJobStore, type JobStore } from "./store.js";

/** Does the work of one job type. It should stop soon after `signal` aborts. */
export type JobHandler = (job: Job, signal: AbortSignal) => Promise<void>;

export interface JobQueueOptions {
  database: Database;
  /** By job type. A job of a type with no handler fails without retries. */
  handlers: Record<string, JobHandler>;
  /** Jobs that run at the same time. */
  concurrency?: number;
  retryPolicy?: RetryPolicy;
  /** How often to look for jobs that became due; new jobs are picked up at once. */
  pollIntervalMs?: number;
  /** How long `stop` lets running jobs finish before it aborts them. */
  shutdownGraceMs?: number;
  /** How long a finished (done) job stays in the table before it is removed. */
  doneRetentionMs?: number;
  /** Called with errors that do not stop the queue, such as a failed cleanup of old jobs. */
  onError?: (error: unknown) => void;
  /** Where failed jobs and database errors are reported. Nothing is logged without it. */
  log?: JobQueueLog;
}

/** The part of the app's logger the queue uses. */
export interface JobQueueLog {
  error: (fields: object, message: string) => void;
  warn: (fields: object, message: string) => void;
  info: (fields: object, message: string) => void;
}

export interface JobQueue {
  /** Adds a job and returns its id. `runAfter` delays it. */
  enqueue: (type: string, payload: JobPayload, runAfter?: Date) => Promise<string>;
  find: (id: string) => Promise<Job | undefined>;
  /** Puts jobs left running by a crash back in the queue, then starts working. */
  start: () => Promise<void>;
  /** Stops taking jobs and waits for the running ones (aborting them after the grace period). */
  stop: () => Promise<void>;
}

const defaultDoneRetentionMs = 7 * 24 * 60 * 60 * 1000;
const cleanupIntervalMs = 60 * 60 * 1000;

/** An in-process queue over the `jobs` table: no Redis, and a restart loses nothing. */
export function createJobQueue(options: JobQueueOptions): JobQueue {
  const store = createJobStore(options.database);
  const concurrency = options.concurrency ?? 1;
  const retryPolicy = options.retryPolicy ?? defaultRetryPolicy;
  const pollIntervalMs = options.pollIntervalMs ?? 1000;
  const shutdownGraceMs = options.shutdownGraceMs ?? 10_000;
  const doneRetentionMs = options.doneRetentionMs ?? defaultDoneRetentionMs;
  const running = new Set<Promise<void>>();
  let abortController = new AbortController();
  let started = false;
  let timer: NodeJS.Timeout | undefined;
  let cleanupTimer: NodeJS.Timeout | undefined;
  let filling: Promise<void> | undefined;
  let databaseFailing = false;

  // The queue polls every second: a database that is down is reported once, then again after it recovered.
  function reportDatabaseError(error: unknown): void {
    if (databaseFailing) return;
    databaseFailing = true;
    options.log?.error({ err: error }, "the job queue cannot reach the database");
  }

  async function runJob(job: Job): Promise<void> {
    try {
      const handler = options.handlers[job.type];
      if (!handler) {
        options.log?.error(
          describeJobFailure(job, new Error("No handler for this job type")),
          "job failed for good",
        );
        await store.fail(job.id, `No handler for job type "${job.type}"`);
        return;
      }
      await handler(job, abortController.signal);
      await store.complete(job.id);
    } catch (error) {
      // Left running on purpose: the next start puts it back in the queue.
      if (abortController.signal.aborted) return;
      await recordFailure(store, job, error, retryPolicy, options.log);
    }
  }

  async function claimWhileThereIsRoom(): Promise<void> {
    while (started && running.size < concurrency) {
      const job = await store.claimNext(new Date());
      if (databaseFailing) {
        databaseFailing = false;
        options.log?.info({}, "the job queue reaches the database again");
      }
      if (!job) break;
      const promise = runJob(job)
        .catch(reportDatabaseError) // the job stays running until the next start
        .finally(() => {
          running.delete(promise);
          wake();
        });
      running.add(promise);
    }
  }

  async function removeOldDoneJobs(): Promise<void> {
    // A failure is reported and the cleanup is tried again at the next run
    await store
      .removeDoneBefore(new Date(Date.now() - doneRetentionMs))
      .catch((error: unknown) => options.onError?.(error));
  }

  function wake(): void {
    if (!started || filling) return;
    const current = claimWhileThereIsRoom()
      .catch(reportDatabaseError) // retried at the next poll
      .finally(() => {
        filling = undefined;
      });
    filling = current;
  }

  return {
    async enqueue(type, payload, runAfter = new Date()) {
      const id = randomUUID();
      await store.insert({ id, type, payload, runAfter });
      wake();
      return id;
    },
    find: (id) => store.find(id),
    async start() {
      if (started) return;
      await store.recoverRunning(new Date(), retryPolicy.maxAttempts);
      await removeOldDoneJobs();
      cleanupTimer = setInterval(() => void removeOldDoneJobs(), cleanupIntervalMs);
      cleanupTimer.unref();
      abortController = new AbortController();
      started = true;
      timer = setInterval(wake, pollIntervalMs);
      timer.unref();
      wake();
    },
    async stop() {
      started = false;
      clearInterval(timer);
      clearInterval(cleanupTimer);
      const grace = setTimeout(() => {
        abortController.abort();
      }, shutdownGraceMs);
      await filling;
      await Promise.all(running);
      clearTimeout(grace);
    },
  };
}

async function recordFailure(
  store: JobStore,
  job: Job,
  error: unknown,
  policy: RetryPolicy,
  log: JobQueueLog | undefined,
) {
  const message = error instanceof Error ? error.message : String(error);
  const decision = decideRetry(job.attempts, new Date(), policy);
  if (decision.status === "failed") {
    log?.error(describeJobFailure(job, error), "job failed for good");
    await store.fail(job.id, message);
  } else {
    log?.warn(describeJobFailure(job, error), "job failed, it will be tried again");
    await store.reschedule(job.id, decision.runAfter, message);
  }
}
