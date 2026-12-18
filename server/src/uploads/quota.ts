export interface QuotaCheck {
  /** Null means the user has no limit. */
  quotaBytes: number | null;
  /** Bytes of all the user's media, trash included. */
  usedBytes: number;
  incomingBytes: number;
}

/** Whether the file fits: ending exactly at the quota is allowed, one byte over is not. */
export function fitsQuota({ quotaBytes, usedBytes, incomingBytes }: QuotaCheck): boolean {
  return quotaBytes === null || usedBytes + incomingBytes <= quotaBytes;
}
