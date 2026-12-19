import { afterEach, describe, expect, it } from "vitest";
import { createTestApp, type TestApp } from "./helpers/app.js";

let testApp: TestApp | undefined;

afterEach(async () => {
  await testApp?.close();
  testApp = undefined;
});

async function start() {
  testApp = await createTestApp();
  const { app } = testApp;
  const attempt = (remoteAddress: string, password: string) =>
    app.inject({
      method: "POST",
      url: "/api/v1/auth/login",
      remoteAddress,
      payload: { username: "admin", password },
    });
  return { attempt };
}

type Attempt = Awaited<ReturnType<typeof start>>["attempt"];

/** Wrong passwords from many different addresses until the account's own count is used up. */
async function fillAccountCount(attempt: Attempt) {
  for (let index = 0; index < 100; index += 1) {
    await attempt(`10.20.${String(Math.floor(index / 200))}.${String(index + 1)}`, "wrong-password");
  }
}

describe("sign-in counts per network and account", () => {
  it("lets a network that signed in before keep signing in when the account count is used up", async () => {
    const { attempt } = await start();
    expect((await attempt("10.9.0.1", "correct-horse")).statusCode).toBe(200);
    await fillAccountCount(attempt);
    expect((await attempt("10.9.0.1", "correct-horse")).statusCode).toBe(200);
  }, 60_000);

  it("answers 429 to a network that has not signed in before when the account count is used up", async () => {
    const { attempt } = await start();
    expect((await attempt("10.9.0.1", "correct-horse")).statusCode).toBe(200);
    await fillAccountCount(attempt);
    const unknown = await attempt("10.9.9.9", "correct-horse");
    expect(unknown.statusCode).toBe(429);
    expect(Number(unknown.headers["retry-after"])).toBeGreaterThan(0);
  }, 60_000);

  it("counts wrong passwords from a known network towards its own limit", async () => {
    const { attempt } = await start();
    expect((await attempt("10.9.0.1", "correct-horse")).statusCode).toBe(200);
    await fillAccountCount(attempt);
    // The sign-in above was the first of ten attempts from this network.
    for (let count = 0; count < 9; count += 1) {
      expect((await attempt("10.9.0.1", "wrong-password")).statusCode).toBe(401);
    }
    expect((await attempt("10.9.0.1", "correct-horse")).statusCode).toBe(429);
  }, 60_000);

  it("does not let a known network sign in once the account was only known from a failure", async () => {
    const { attempt } = await start();
    expect((await attempt("10.9.0.1", "wrong-password")).statusCode).toBe(401);
    await fillAccountCount(attempt);
    expect((await attempt("10.9.0.1", "correct-horse")).statusCode).toBe(429);
  }, 60_000);

  it("shares one count between addresses in the same IPv6 network", async () => {
    const { attempt } = await start();
    for (let count = 0; count < 10; count += 1) {
      await attempt(`2001:db8:1:2::${String(count + 1)}`, "wrong-password");
    }
    expect((await attempt("2001:db8:1:2:ffff::1", "correct-horse")).statusCode).toBe(429);
    expect((await attempt("2001:db8:1:3::1", "correct-horse")).statusCode).toBe(200);
  });

  it("counts an IPv4-mapped IPv6 address as its IPv4 address", async () => {
    const { attempt } = await start();
    for (let count = 0; count < 5; count += 1) await attempt("::ffff:10.6.0.1", "wrong-password");
    for (let count = 0; count < 5; count += 1) await attempt("10.6.0.1", "wrong-password");
    expect((await attempt("10.6.0.1", "correct-horse")).statusCode).toBe(429);
  });

  it("keeps separate counts for different IPv4 addresses", async () => {
    const { attempt } = await start();
    for (let count = 0; count < 10; count += 1) await attempt("10.7.0.1", "wrong-password");
    expect((await attempt("10.7.0.2", "correct-horse")).statusCode).toBe(200);
  });
});
