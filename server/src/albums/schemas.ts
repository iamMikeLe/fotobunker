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

export const AlbumList = Type.Object({ albums: Type.Array(Album) });
export const CreateAlbumBody = Type.Object({ name: Type.String({ minLength: 1, maxLength: 100 }) });
export const UpdateAlbumBody = Type.Object({
  name: Type.Optional(Type.String({ minLength: 1, maxLength: 100 })),
  coverMediaId: Type.Optional(Type.Union([Id, Type.Null()])),
});
export const AddAlbumMediaBody = Type.Object({
  mediaIds: Type.Array(Id, { minItems: 1, maxItems: 500 }),
});
export const AlbumMediaParameters = Type.Object({ id: Id, mediaId: Id });
