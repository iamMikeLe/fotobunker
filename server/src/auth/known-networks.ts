const defaultLimit = 10_000;
const defaultPerAccount = 20;
const defaultLifetimeMs = 30 * 24 * 60 * 60 * 1000;

export interface KnownNetworks {
  /** Notes that this account signed in from this network just now. */
  remember: (username: string, network: string) => void;
  has: (username: string, network: string) => boolean;
}

interface Options {
  /** Most pairs kept in total. */
  limit?: number;
  /** Most networks kept for one account. */
  perAccount?: number;
  lifetimeMs?: number;
  now?: () => number;
}

/**
 * Account and network pairs with a recent successful sign-in, kept in memory. It remembers up to
 * `perAccount` networks per account and `limit` pairs in total; the least recently used go first.
 */
export function createKnownNetworks({
  limit = defaultLimit,
  perAccount = defaultPerAccount,
  lifetimeMs = defaultLifetimeMs,
  now = Date.now,
}: Options = {}): KnownNetworks {
  // Insertion order is the age order in both maps: renewing an entry moves it to the end.
  const accounts = new Map<string, Map<string, number>>();
  let total = 0;

  function dropOldest(networks: Map<string, number>): void {
    for (const oldest of networks.keys()) {
      networks.delete(oldest);
      total -= 1;
      return;
    }
  }

  return {
    remember(username, network) {
      const networks = accounts.get(username) ?? new Map<string, number>();
      accounts.delete(username);
      accounts.set(username, networks);
      if (networks.delete(network)) total -= 1;
      networks.set(network, now() + lifetimeMs);
      total += 1;
      if (networks.size > perAccount) dropOldest(networks);
      for (const [name, held] of accounts) {
        if (total <= limit) break;
        dropOldest(held);
        if (held.size === 0) accounts.delete(name);
      }
    },
    has(username, network) {
      const networks = accounts.get(username);
      const expiry = networks?.get(network);
      if (networks === undefined || expiry === undefined) return false;
      if (expiry > now()) return true;
      networks.delete(network);
      total -= 1;
      if (networks.size === 0) accounts.delete(username);
      return false;
    },
  };
}
