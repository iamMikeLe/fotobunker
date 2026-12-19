import type { User } from "../database/types.js";

/** How long a removed user stays in the bin before they and their files are deleted for good. */
export const binRetentionMs = 30 * 24 * 60 * 60 * 1000;

/** Users removed at or before this time are past the bin and can no longer be restored. */
export function binCutoff(now: Date): Date {
  return new Date(now.getTime() - binRetentionMs);
}

/** Whether the person can sign in and act: neither disabled nor in the bin. */
export function canAct(user: User): boolean {
  return user.disabledAt === null && user.removedAt === null;
}
