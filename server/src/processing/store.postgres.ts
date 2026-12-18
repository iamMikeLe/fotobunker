import { and, asc, desc, eq, inArray, lt, lte, or, sql } from "drizzle-orm";
import type { NodePgDatabase } from "drizzle-orm/node-postgres";
import { jobs } from "../database/schema.postgres.js";
import { interruptedError, type JobStore } from "./store.js";

// Keep in step with store.sqlite.ts.
export function createPostgresJobStore(db: NodePgDatabase): JobStore {
  return {
    insert: async (job) => {
      await db.insert(jobs).values(job);
    },
    find: async (id) => {
      const [row] = await db.select().from(jobs).where(eq(jobs.id, id));
      return row;
    },
    // SKIP LOCKED lets two workers claim different jobs without waiting for each other.
    claimNext: (now) =>
      db.transaction(async (transaction) => {
        const [next] = await transaction
          .select()
          .from(jobs)
          .where(and(eq(jobs.status, "pending"), lte(jobs.runAfter, now)))
          .orderBy(asc(jobs.runAfter))
          .limit(1)
          .for("update", { skipLocked: true });
        if (!next) return undefined;
        const [claimed] = await transaction
          .update(jobs)
          .set({ status: "running", attempts: next.attempts + 1 })
          .where(eq(jobs.id, next.id))
          .returning();
        return claimed;
      }),
    complete: async (id) => {
      await db.update(jobs).set({ status: "done", error: null }).where(eq(jobs.id, id));
    },
    reschedule: async (id, runAfter, error) => {
      await db.update(jobs).set({ status: "pending", runAfter, error }).where(eq(jobs.id, id));
    },
    mediaJobState: async (mediaId, types) => {
      const forMedia = and(
        inArray(jobs.type, types),
        sql`${jobs.payload}->>'mediaId' = ${mediaId}`,
      );
      const [active] = await db
        .select({ id: jobs.id })
        .from(jobs)
        .where(and(forMedia, or(eq(jobs.status, "pending"), eq(jobs.status, "running"))))
        .limit(1);
      if (active) return "active";
      const [latest] = await db
        .select({ status: jobs.status })
        .from(jobs)
        .where(forMedia)
        .orderBy(desc(jobs.runAfter))
        .limit(1);
      return latest?.status === "failed" ? "failed" : "none";
    },
    fail: async (id, error) => {
      await db.update(jobs).set({ status: "failed", error }).where(eq(jobs.id, id));
    },
    removeDoneBefore: async (cutoff) =>
      (
        await db
          .delete(jobs)
          .where(and(eq(jobs.status, "done"), lt(jobs.runAfter, cutoff)))
          .returning({ id: jobs.id })
      ).length,
    recoverRunning: (now, maxAttempts) =>
      db.transaction(async (transaction) => {
        await transaction
          .update(jobs)
          .set({ status: "failed", error: interruptedError })
          .where(and(eq(jobs.status, "running"), sql`${jobs.attempts} >= ${maxAttempts}`));
        await transaction
          .update(jobs)
          .set({ status: "pending", runAfter: now })
          .where(eq(jobs.status, "running"));
      }),
  };
}
