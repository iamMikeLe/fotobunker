import { isIPv6 } from "node:net";
import { Address6 } from "ip-address";

const ipv6PrefixLength = "64";
const defaultLimit = 10_000;
const defaultLifetimeMs = 30 * 24 * 60 * 60 * 1000;

/**
 * The part of an address that counts as one network: the address itself for IPv4 (and for IPv4
 * mapped into IPv6), the /64 prefix for IPv6. This is the grouping `@fastify/rate-limit` uses by
 * default, so every sign-in limit sees the same network.
 */
export function networkOf(ip: string): string {
  if (!isIPv6(ip)) return ip.toLowerCase();
  const address = new Address6(ip);
  if (address.isMapped4()) return address.to4().correctForm();
  return new Address6(`${ip}/${ipv6PrefixLength}`).startAddress().correctForm();
}

export interface KnownNetworks {
  /** Notes that this account signed in from this network just now. */
  remember: (username: string, network: string) => void;
  has: (username: string, network: string) => boolean;
}

interface Options {
  limit?: number;
  lifetimeMs?: number;
  now?: () => number;
}

/** Account and network pairs with a recent successful sign-in, kept in memory with a size cap. */
export function createKnownNetworks({
  limit = defaultLimit,
  lifetimeMs = defaultLifetimeMs,
  now = Date.now,
}: Options = {}): KnownNetworks {
  // Insertion order is the age order: renewing an entry moves it to the end.
  const expiresAt = new Map<string, number>();
  const keyOf = (username: string, network: string) => JSON.stringify([username, network]);
  return {
    remember(username, network) {
      const key = keyOf(username, network);
      expiresAt.delete(key);
      expiresAt.set(key, now() + lifetimeMs);
      for (const oldest of expiresAt.keys()) {
        if (expiresAt.size <= limit) break;
        expiresAt.delete(oldest);
      }
    },
    has(username, network) {
      const key = keyOf(username, network);
      const expiry = expiresAt.get(key);
      if (expiry === undefined) return false;
      if (expiry > now()) return true;
      expiresAt.delete(key);
      return false;
    },
  };
}
