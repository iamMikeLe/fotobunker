import { createHash } from "node:crypto";
import type { Readable } from "node:stream";
import type { buildApp } from "../../src/app.js";

type App = ReturnType<typeof buildApp>;

function encodeMetadata(fields: Record<string, string>): string {
  return Object.entries(fields)
    .map(([key, value]) => `${key} ${Buffer.from(value).toString("base64")}`)
    .join(",");
}

/**
 * Creates a tus upload of a photo and returns `finish`, which sends all the bytes in one request
 * (the request that completes the upload). The request is not awaited here, so a test can act
 * while it is running.
 */
export async function startPhotoUpload(app: App, authorization: string, bytes: Buffer) {
  const created = await app.inject({
    method: "POST",
    url: "/api/v1/uploads",
    headers: {
      authorization,
      "tus-resumable": "1.0.0",
      "upload-length": String(bytes.length),
      "upload-metadata": encodeMetadata({
        sha256: createHash("sha256").update(bytes).digest("hex"),
        taken_at: "2024-06-15T10:30:00+02:00",
        timezone: "Europe/Paris",
        kind: "photo",
        mime: "image/jpeg",
        width: "4080",
        height: "3060",
        original_bytes: String(bytes.length + 1000),
        preset: "balanced",
      }),
    },
  });
  const location = new URL(String(created.headers["location"])).pathname;
  return {
    bytes,
    /** The upload's id, which names its files in the `uploads/` folder. */
    id: location.split("/").pop() ?? "",
    /** `body` replaces the bytes, for example with a stream that sends them later. */
    finish: (body: Buffer | Readable = bytes) =>
      app.inject({
        method: "PATCH",
        url: location,
        headers: {
          authorization,
          "tus-resumable": "1.0.0",
          "upload-offset": "0",
          "content-type": "application/offset+octet-stream",
        },
        payload: body,
      }),
  };
}
