import { statfs } from "node:fs/promises";
import type { UserStore } from "../users/store.js";

/** Library size, free space on the data volume, and each user's use and quota. */
export async function buildAdminStorageReport(store: UserStore, dataDirectory: string) {
  const [users, usage, disk] = await Promise.all([
    store.listUsers(),
    store.usageByUser(),
    statfs(dataDirectory),
  ]);
  const usageByUserId = new Map(usage.map((row) => [row.userId, row]));
  const perUser = users.map((user) => ({
    userId: user.id,
    username: user.username,
    usedBytes: usageByUserId.get(user.id)?.usedBytes ?? 0,
    savedBytes: usageByUserId.get(user.id)?.savedBytes ?? 0,
    quotaBytes: user.quotaBytes,
  }));
  return {
    totalUsedBytes: perUser.reduce((total, user) => total + user.usedBytes, 0),
    freeBytes: disk.bavail * disk.bsize,
    users: perUser,
  };
}
