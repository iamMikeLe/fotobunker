import { describe, expect, it } from "vitest";
import { createKnownNetworks, networkOf } from "./known-networks.js";

describe("networkOf", () => {
  it("keeps IPv4 addresses as they are", () => {
    expect(networkOf("203.0.113.7")).toBe("203.0.113.7");
  });

  it("groups IPv6 addresses by their /64 network", () => {
    expect(networkOf("2001:db8:1:2::1")).toBe(networkOf("2001:db8:1:2:ffff::9"));
    expect(networkOf("2001:db8:1:2::1")).not.toBe(networkOf("2001:db8:1:3::1"));
  });

  it("reads an IPv4-mapped IPv6 address as IPv4", () => {
    expect(networkOf("::ffff:203.0.113.7")).toBe("203.0.113.7");
  });
});

describe("createKnownNetworks", () => {
  it("remembers a network for one account only", () => {
    const known = createKnownNetworks({ limit: 10, lifetimeMs: 1000, now: () => 0 });
    known.remember("alice", "203.0.113.7");
    expect(known.has("alice", "203.0.113.7")).toBe(true);
    expect(known.has("bob", "203.0.113.7")).toBe(false);
    expect(known.has("alice", "203.0.113.8")).toBe(false);
  });

  it("forgets a network after its lifetime, and renewing it extends the lifetime", () => {
    let time = 0;
    const known = createKnownNetworks({ limit: 10, lifetimeMs: 1000, now: () => time });
    known.remember("alice", "a");
    known.remember("bob", "b");
    time = 600;
    known.remember("bob", "b");
    time = 1200;
    expect(known.has("alice", "a")).toBe(false);
    expect(known.has("bob", "b")).toBe(true);
  });

  it("drops the oldest entries past its size limit", () => {
    const known = createKnownNetworks({ limit: 2, lifetimeMs: 1000, now: () => 0 });
    known.remember("a", "1");
    known.remember("b", "1");
    known.remember("c", "1");
    expect(known.has("a", "1")).toBe(false);
    expect(known.has("b", "1")).toBe(true);
    expect(known.has("c", "1")).toBe(true);
  });
});
