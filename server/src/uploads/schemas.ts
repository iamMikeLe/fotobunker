import { Type } from "typebox";

const tusVersion = Type.Literal("1.0.0", { description: "tus protocol version" });

export const UploadParameters = Type.Object({
  id: Type.String({ description: "Upload id from the Location header of the creating request" }),
});

export const CreateUploadHeaders = Type.Object({
  "tus-resumable": tusVersion,
  "upload-length": Type.String({ pattern: "^[0-9]+$", description: "Size of the file in bytes" }),
  "upload-metadata": Type.String({
    description:
      "tus metadata: comma-separated `key base64value` pairs. Keys: sha256, mime, takenAt, preset, originalBytes.",
  }),
});

export const OffsetHeaders = Type.Object({ "tus-resumable": tusVersion });

export const ChunkHeaders = Type.Object({
  "tus-resumable": tusVersion,
  "upload-offset": Type.String({ pattern: "^[0-9]+$", description: "Bytes already stored" }),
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
  description: "Chunk stored",
  headers: {
    "Upload-Offset": { type: "string", description: "Bytes stored after this chunk" },
    "Tus-Resumable": { type: "string" },
  },
});

export const ChunkBody = Type.String({
  format: "binary",
  description: "The next bytes of the file",
});
