/** What to send for a `Range` header: the whole file, one part (inclusive bytes), or a 416. */
export type RangeDecision =
  | { status: "full" }
  | { status: "partial"; start: number; end: number }
  | { status: "unsatisfiable" };

const singleRange = /^bytes=(\d*)-(\d*)$/i;

/**
 * Reads a `Range` header for a file of `size` bytes (RFC 9110, section 14). Only a single byte
 * range is served. A header that is missing, has another unit, is malformed, reversed or asks for
 * several ranges is ignored, which the RFC allows: the answer is the whole file.
 */
export function parseRange(header: string | undefined, size: number): RangeDecision {
  const match = header === undefined ? null : singleRange.exec(header.trim());
  const first = match?.[1] ?? "";
  const last = match?.[2] ?? "";
  if (first === "" && last === "") return { status: "full" };

  if (first === "") {
    // A suffix range: the last N bytes, or the whole file when N is larger.
    const length = Number(last);
    if (length === 0 || size === 0) return { status: "unsatisfiable" };
    return { status: "partial", start: Math.max(0, size - length), end: size - 1 };
  }

  const start = Number(first);
  if (last !== "" && Number(last) < start) return { status: "full" };
  if (start >= size) return { status: "unsatisfiable" };
  const end = last === "" ? size - 1 : Math.min(Number(last), size - 1);
  return { status: "partial", start, end };
}
