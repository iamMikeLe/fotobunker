import { describe, expect, it } from "vitest";
import { createKnownNetworks } from "./known-networks.js";

describe("createKnownNetworks", () => {
  it("remembers a network for one account only", () => {
    const known = createKnownNetworks({ now: () => 0 });
    known.remember("alice", "203.0.113.7");
    expect(known.has("alice", "203.0.113.7")).toBe(true);
    expect(known.has("bob", "203.0.113.7")).toBe(false);
    expect(known.has("alice", "203.0.113.8")).toBe(false);
  });

  it("forgets a network after its lifetime, and renewing it extends the lifetime", () => {
    let time = 0;
    const known = createKnownNetworks({ lifetimeMs: 1000, now: () => time });
    known.remember("alice", "a");
    known.remember("bob", "b");
    time = 600;
    known.remember("bob", "b");
    time = 1200;
    expect(known.has("alice", "a")).toBe(false);
    expect(known.has("bob", "b")).toBe(true);
  });

  it("remembers up to a set number of networks per account, oldest first out", () => {
    const known = createKnownNetworks({ perAccount: 2, now: () => 0 });
    known.remember("alice", "1");
    known.remember("alice", "2");
    known.remember("alice", "3");
    expect(known.has("alice", "1")).toBe(false);
    expect(known.has("alice", "2")).toBe(true);
    expect(known.has("alice", "3")).toBe(true);
  });

  it("keeps another account's network when one account fills its share", () => {
    const known = createKnownNetworks({ perAccount: 3, now: () => 0 });
    known.remember("bob", "home");
    for (let index = 0; index < 50; index += 1) known.remember("alice", `network-${String(index)}`);
    expect(known.has("bob", "home")).toBe(true);
  });

  it("keeps to its total size", () => {
    const known = createKnownNetworks({ limit: 2, now: () => 0 });
    known.remember("a", "1");
    known.remember("b", "1");
    known.remember("c", "1");
    expect(known.has("a", "1")).toBe(false);
    expect(known.has("b", "1")).toBe(true);
    expect(known.has("c", "1")).toBe(true);
  });
});
