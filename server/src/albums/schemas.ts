import { Type } from "typebox";
import { component } from "../api/components.js";
import { Id, Timestamp } from "../api/shared-schemas.js";

export const albumComponent = component(
  "Album",
  Type.Object({
    id: Id,
    name: Type.String(),
    coverMediaId: Type.Union([Id, Type.Null()]),
    mediaCount: Type.Integer({ minimum: 0 }),
    createdAt: Timestamp,
  }),
);
export const Album = albumComponent.ref;

export const albumListComponent = component(
  "AlbumList",
  Type.Object({ albums: Type.Array(Album) }),
);
export const AlbumList = albumListComponent.ref;

// Request bodies use plain schemas; the title names the generated client type.
export const CreateAlbumBody = Type.Object(
  { name: Type.String({ minLength: 1, maxLength: 100, pattern: "\\S" }) },
  { title: "CreateAlbumRequest" },
);
export const UpdateAlbumBody = Type.Object(
  {
    name: Type.Optional(Type.String({ minLength: 1, maxLength: 100, pattern: "\\S" })),
    coverMediaId: Type.Optional(Type.Union([Id, Type.Null()])),
  },
  { title: "UpdateAlbumRequest" },
);
export const AddAlbumMediaBody = Type.Object(
  { mediaIds: Type.Array(Id, { minItems: 1, maxItems: 500 }) },
  { title: "AddMediaToAlbumRequest" },
);
export const RemoveAlbumMediaBody = Type.Object(
  { mediaIds: Type.Array(Id, { minItems: 1, maxItems: 500 }) },
  { title: "RemoveMediaFromAlbumRequest" },
);
export const AlbumMediaParameters = Type.Object({ id: Id, mediaId: Id });
