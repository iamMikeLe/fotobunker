import type { FastifyReply, FastifyRequest } from "fastify";
import type { Storage } from "../storage/storage.js";
import { matchesIfNoneMatch, matchesIfRange } from "./preconditions.js";
import { parseRange } from "./range.js";

export interface StoredFile {
  key: string;
  bytes: number;
  contentType: string;
  /** A strong validator, quotes included. */
  etag: string;
  /** Sent as `Content-Disposition` when set. */
  disposition?: string;
}

/**
 * Answers a GET or HEAD for a stored file: 304 when the client's copy is current, 416 for a range
 * past the end, 206 for one byte range, otherwise 200 with the whole file. The file is streamed
 * from storage, never held in memory. The caller has already checked who may see it.
 */
export async function sendStoredFile(
  storage: Storage,
  request: FastifyRequest,
  reply: FastifyReply,
  file: StoredFile,
): Promise<FastifyReply> {
  // Private: the file belongs to one user. The tag lets the app revalidate cheaply.
  reply.header("cache-control", "private, no-cache");
  reply.header("etag", file.etag);
  reply.header("accept-ranges", "bytes");

  if (matchesIfNoneMatch(request.headers["if-none-match"], file.etag)) {
    return reply.code(304).send();
  }

  const ifRange = request.headers["if-range"];
  const rangeHeader = matchesIfRange(
    Array.isArray(ifRange) ? ifRange.join(",") : ifRange,
    file.etag,
  )
    ? request.headers.range
    : undefined;
  const range = parseRange(rangeHeader, file.bytes);
  if (range.status === "unsatisfiable") {
    return reply
      .code(416)
      .header("content-range", `bytes */${String(file.bytes)}`)
      .send({
        code: "range_not_satisfiable",
        message: "The requested range is outside the file",
      });
  }

  // Open the file first: when that fails nothing of a success answer has been set yet.
  const head = request.method === "HEAD";
  const part = range.status === "partial" ? range : undefined;
  const content = head
    ? undefined
    : await storage.read(file.key, part && { start: part.start, end: part.end });

  reply.header("content-type", file.contentType);
  reply.header("x-content-type-options", "nosniff");
  reply.header("content-security-policy", "sandbox; default-src 'none'");
  if (file.disposition !== undefined) reply.header("content-disposition", file.disposition);
  if (part) {
    reply.code(206);
    reply.header(
      "content-range",
      `bytes ${String(part.start)}-${String(part.end)}/${String(file.bytes)}`,
    );
    reply.header("content-length", part.end - part.start + 1);
  } else {
    reply.header("content-length", file.bytes);
  }
  return reply.send(content);
}
