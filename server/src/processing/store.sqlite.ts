import { and, asc, eq, lte, sql } from "drizzle-orm";
import type { BetterSQLite3Database } from "drizzle-orm/better-sqlite3";
import { jobs } from "../database/schema.sqlite.js";
import { interruptedError, type JobStore } from "./store.js";

// Keep in step with store.postgres.ts.
export function createSqliteJobStore(db: BetterSQLite3Database): JobStore {
  return {
    insert: (job) => {
      db.insert(jobs).values(job).run();
      return Promise.resolve();
    },
    find: (id) => Promise.resolve(db.select().from(jobs).where(eq(jobs.id, id)).get()),
    // One process owns the file and better-sqlite3 is synchronous, so select-then-update cannot interleave.
    claimNext: (now) =>
      Promise.resolve(
        db.transaction((transaction) => {
          const next = transaction
            .select()
            .from(jobs)
            .where(and(eq(jobs.status, "pending"), lte(jobs.runAfter, now)))
            .orderBy(asc(jobs.runAfter))
            .limit(1)
            .get();
          if (!next) return undefined;
          return transaction
            .update(jobs)
            .set({ status: "running", attempts: next.attempts + 1 })
            .where(eq(jobs.id, next.id))
            .returning()
            .get();
        }),
      ),
    complete: (id) => {
      db.update(jobs).set({ status: "done", error: null }).where(eq(jobs.id, id)).run();
      return Promise.resolve();
    },
    reschedule: (id, runAfter, error) => {
      db.update(jobs).set({ status: "pending", runAfter, error }).where(eq(jobs.id, id)).run();
      return Promise.resolve();
    },
    fail: (id, error) => {
      db.update(jobs).set({ status: "failed", error }).where(eq(jobs.id, id)).run();
      return Promise.resolve();
    },
    recoverRunning: (now, maxAttempts) => {
      db.transaction((transaction) => {
        transaction
          .update(jobs)
          .set({ status: "failed", error: interruptedError })
          .where(and(eq(jobs.status, "running"), sql`${jobs.attempts} >= ${maxAttempts}`))
          .run();
        transaction
          .update(jobs)
          .set({ status: "pending", runAfter: now })
          .where(eq(jobs.status, "running"))
          .run();
      });
      return Promise.resolve();
    },
  };
}
