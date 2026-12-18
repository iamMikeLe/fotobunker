function stripWeak(tag: string): string {
  return tag.startsWith("W/") ? tag.slice(2) : tag;
}

/** `If-None-Match` uses weak comparison: true means the client's copy is current (answer 304). */
export function matchesIfNoneMatch(header: string | undefined, etag: string): boolean {
  if (header === undefined) return false;
  if (header.trim() === "*") return true;
  return header.split(",").some((tag) => stripWeak(tag.trim()) === etag);
}

/**
 * `If-Range` needs a strong match: false means ignore the `Range` header and send the whole file.
 * A date is never matched, because the files have no `Last-Modified`.
 */
export function matchesIfRange(header: string | undefined, etag: string): boolean {
  return header === undefined || header.trim() === etag;
}
