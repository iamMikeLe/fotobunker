import type { FastifyReply } from "fastify";
import { codesByStatus } from "../api/errors.js";
import { errorBody } from "./rejection.js";

function isErrorShape(text: string): boolean {
  try {
    const parsed: unknown = JSON.parse(text);
    return (
      typeof parsed === "object" &&
      parsed !== null &&
      "code" in parsed &&
      typeof parsed.code === "string" &&
      "message" in parsed &&
      typeof parsed.message === "string"
    );
  } catch {
    return false;
  }
}

/**
 * Sends tus's answer through Fastify. Every status of 400 and above leaves as JSON in the error
 * shape: tus writes some refusals itself as plain text (for example a malformed header), and
 * those become the status's code with tus's text as the message. Server errors never show text.
 */
export async function relayTusResponse(
  reply: FastifyReply,
  response: Response,
  logFailure: (details: string) => void,
) {
  const text = await response.text();
  reply.code(response.status);
  const skipped = new Set(["content-length", "content-type", "transfer-encoding"]);
  for (const [name, value] of response.headers) {
    if (!skipped.has(name)) reply.header(name, value);
  }
  if (response.status < 400) return reply.send(text === "" ? undefined : text);

  reply.type("application/json");
  if (isErrorShape(text)) return reply.send(text);
  if (response.status >= 500) {
    logFailure(text.trim());
    return reply.send(errorBody("internal_error", "Something went wrong on the server"));
  }
  const code = codesByStatus[response.status] ?? "request_failed";
  return reply.send(errorBody(code, text.trim() || "The request was refused"));
}
