import { Type } from "typebox";
import { component } from "../api/components.js";
import { Bytes, Id, Sha256, Timestamp } from "../api/shared-schemas.js";
import { PresetName } from "../presets/schemas.js";

export const gpsComponent = component(
  "Gps",
  Type.Object({ latitude: Type.Number(), longitude: Type.Number() }),
);

export const mediaCheckComponent = component(
  "MediaCheck",
  Type.Object({
    mediaId: Type.Union([Id, Type.Null()], {
      description: "The existing item with this checksum; null when the file is not on the server",
    }),
  }),
);
export const MediaCheck = mediaCheckComponent.ref;

export const mediaItemComponent = component(
  "MediaItem",
  Type.Object({
    id: Id,
    kind: Type.Union([Type.Literal("photo"), Type.Literal("video")]),
    sha256: Sha256,
    bytes: Bytes,
    originalBytes: Bytes,
    width: Type.Integer({ minimum: 1 }),
    height: Type.Integer({ minimum: 1 }),
    durationMs: Type.Union([Type.Integer({ minimum: 0 }), Type.Null()], {
      description: "Null for photos",
    }),
    takenAt: Timestamp,
    timezone: Type.Union([Type.String(), Type.Null()], {
      description:
        "IANA name such as Europe/Paris, or a fixed offset such as +02:00 or Z, as the phone sent it",
    }),
    mime: Type.String(),
    hdr: Type.Boolean(),
    preset: Type.Union([PresetName, Type.Null()], {
      description: "Null when the original was uploaded unchanged",
    }),
    gps: Type.Union([gpsComponent.ref, Type.Null()]),
    createdAt: Timestamp,
    deletedAt: Type.Union([Timestamp, Type.Null()], {
      description: "Set while the item is in the trash",
    }),
  }),
);
export const MediaItem = mediaItemComponent.ref;

export const mediaPageComponent = component(
  "MediaPage",
  Type.Object({
    items: Type.Array(MediaItem),
    nextCursor: Type.Union([Type.String(), Type.Null()], {
      description: "Pass as `before`; null on the last page",
    }),
  }),
);
export const MediaPage = mediaPageComponent.ref;

export const PageQuery = Type.Object({
  before: Type.Optional(Type.String({ description: "Cursor from the previous page" })),
  limit: Type.Optional(Type.Integer({ minimum: 1, maximum: 200, default: 50 })),
});

export const MoveToTrashBody = Type.Object(
  { mediaIds: Type.Array(Id, { minItems: 1, maxItems: 500 }) },
  { title: "MoveToTrashRequest" },
);

export const CheckQuery = Type.Object({ sha256: Sha256 });
export const MediaParameters = Type.Object({ id: Id });
export const RangeHeaders = Type.Object({
  range: Type.Optional(Type.String({ description: "HTTP byte range, for example `bytes=0-1023`" })),
});

/** A binary body with the content types a route can answer with. */
export function binaryResponse(description: string, ...contentTypes: string[]) {
  return {
    description,
    content: Object.fromEntries(
      contentTypes.map((type) => [type, { schema: { type: "string", format: "binary" } }]),
    ),
  };
}
