import { HttpError } from "../api/errors.js";

/** A position in a list ordered by a time and then the id: the last item of the previous page. */
export interface Cursor {
  time: Date;
  id: string;
}

const cursorPattern =
  /^(-?\d{1,16})_([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})$/;

/** Opaque to clients: they pass it back as `before` and never read it. */
export function encodeCursor({ time, id }: Cursor): string {
  return Buffer.from(`${String(time.getTime())}_${id}`).toString("base64url");
}

/** Throws a 400 for text that is not a cursor this server made. */
export function decodeCursor(text: string): Cursor {
  const match = cursorPattern.exec(Buffer.from(text, "base64url").toString("utf8"));
  const time = new Date(Number(match?.[1]));
  const id = match?.[2];
  if (id === undefined || Number.isNaN(time.getTime())) throw new HttpError(400, "Invalid cursor");
  return { time, id };
}
