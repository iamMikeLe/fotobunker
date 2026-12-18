import type { FastifyInstance } from "fastify";

const oneYearSeconds = 31_536_000;

/**
 * Sets the same security headers on every answer, errors and 404s included. The CSP suits JSON
 * (nothing may load or frame it); file routes replace it with a sandboxing one. HSTS is sent only
 * when `PUBLIC_URL` is https: over plain http browsers ignore it, and a self-hoster who tries the
 * server on http should not get a rule that sticks.
 */
export function registerSecurityHeaders(app: FastifyInstance): void {
  const headers: Record<string, string> = {
    "x-content-type-options": "nosniff",
    "referrer-policy": "no-referrer",
    "x-frame-options": "DENY",
    "content-security-policy": "default-src 'none'; frame-ancestors 'none'",
  };
  if (app.config.publicUrl.startsWith("https://")) {
    headers["strict-transport-security"] = `max-age=${String(oneYearSeconds)}`;
  }
  app.addHook("onRequest", (_request, reply, done) => {
    void reply.headers(headers);
    done();
  });
}
