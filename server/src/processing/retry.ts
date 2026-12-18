export interface RetryPolicy {
  /** How many times a job may run in total, the first run included. */
  maxAttempts: number;
  /** The wait after the first failure; it doubles with each further one. */
  baseDelayMs: number;
  maxDelayMs: number;
}

export const defaultRetryPolicy: RetryPolicy = {
  maxAttempts: 5,
  baseDelayMs: 30_000,
  maxDelayMs: 60 * 60_000,
};

export type RetryDecision = { status: "pending"; runAfter: Date } | { status: "failed" };

/** What happens to a job whose run just failed; `attempts` counts that run. */
export function decideRetry(attempts: number, now: Date, policy: RetryPolicy): RetryDecision {
  if (attempts >= policy.maxAttempts) return { status: "failed" };
  const delay = Math.min(policy.maxDelayMs, policy.baseDelayMs * 2 ** (attempts - 1));
  return { status: "pending", runAfter: new Date(now.getTime() + delay) };
}
