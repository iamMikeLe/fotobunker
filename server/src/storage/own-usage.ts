export interface OwnUsage {
  usedBytes: number;
  savedBytes: number;
}

/** What `GET /me/storage` answers: nothing stored yet counts as zero, no quota stays null. */
export function summarizeOwnStorage(usage: OwnUsage | undefined, quotaBytes: number | null) {
  return { usedBytes: usage?.usedBytes ?? 0, savedBytes: usage?.savedBytes ?? 0, quotaBytes };
}
