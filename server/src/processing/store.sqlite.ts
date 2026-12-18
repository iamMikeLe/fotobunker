import { and, asc, desc, eq, inArray, lt, lte, or, sql } from "drizzle-orm";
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
    mediaJobState: (mediaId, types) => {
      const forMedia = and(
        inArray(jobs.type, types),
        sql`json_extract(${jobs.payload}, '$.mediaId') = ${mediaId}`,
      );
      const active = db
        .select({ id: jobs.id })
        .from(jobs)
        .where(and(forMedia, or(eq(jobs.status, "pending"), eq(jobs.status, "running"))))
        .limit(1)
        .get();
      if (active) return Promise.resolve("active");
      const latest = db
        .select({ status: jobs.status })
        .from(jobs)
        .where(forMedia)
        .orderBy(desc(jobs.runAfter))
        .limit(1)
        .get();
      return Promise.resolve(latest?.status === "failed" ? "failed" : "none");
    },
    fail: (id, error) => {
      db.update(jobs).set({ status: "failed", error }).where(eq(jobs.id, id)).run();
      return Promise.resolve();
    },
    removeDoneBefore: (cutoff) =>
      Promise.resolve(
        db
          .delete(jobs)
          .where(and(eq(jobs.status, "done"), lt(jobs.runAfter, cutoff)))
          .returning({ id: jobs.id })
          .all().length,
      ),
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
