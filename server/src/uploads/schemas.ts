import { Type } from "typebox";

const tusVersion = Type.Literal("1.0.0", { description: "tus protocol version" });

export const UploadParameters = Type.Object({
  id: Type.String({ description: "Upload id from the Location header of the creating request" }),
});

export const CreateUploadHeaders = Type.Object({
  "tus-resumable": tusVersion,
  "upload-length": Type.String({
    pattern: "^(0|[1-9][0-9]*)$",
    description: "Size of the file in bytes",
  }),
  "upload-metadata": Type.String({
    description:
      "tus metadata: comma-separated `key base64value` pairs. Required: `sha256` (lowercase hex), `taken_at` (ISO 8601 with an offset or Z, never local time without one), `kind` (photo or video), `mime`, `width`, `height`, `original_bytes`. Optional: `timezone` (IANA name, or a fixed offset such as `+02:00` or `Z` when the photo only has an offset), `duration_ms`, `hdr` (true or false), `preset`, `original_sha256` (lowercase hex checksum of the original file, when the upload is a smaller copy of it; a hint from the phone that the server cannot verify, used only to recognise duplicates), `latitude` and `longitude` (both or neither). Other keys are ignored.",
  }),
});

export const OffsetHeaders = Type.Object({ "tus-resumable": tusVersion });

export const ChunkHeaders = Type.Object({
  "tus-resumable": tusVersion,
  "upload-offset": Type.String({
    pattern: "^(0|[1-9][0-9]*)$",
    description: "Bytes already stored",
  }),
});

export const UploadCreated = Type.Null({
  description: "Upload created; the Location header holds its URL",
  headers: {
    Location: { type: "string", description: "URL of the upload" },
    "Tus-Resumable": { type: "string" },
  },
});

export const UploadOffset = Type.Null({
  description: "Current offset of the upload",
  headers: {
    "Upload-Offset": { type: "string", description: "Bytes stored so far" },
    "Upload-Length": { type: "string", description: "Total size in bytes" },
    "Tus-Resumable": { type: "string" },
  },
});

export const ChunkAccepted = Type.Null({
  description: "Chunk stored. After the last chunk the file is checked and filed.",
  headers: {
    "Upload-Offset": { type: "string", description: "Bytes stored after this chunk" },
    "Media-Id": {
      type: "string",
      description:
        "After the last chunk: the id of the new media, or of the existing one when the user already had the file",
    },
    "Tus-Resumable": { type: "string" },
  },
});

export const ChunkBody = Type.String({
  format: "binary",
  description: "The next bytes of the file",
});
