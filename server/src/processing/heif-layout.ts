import { open } from "node:fs/promises";

/** One step of the picture's orientation, applied in the order the file lists them. */
export type Transform =
  | { kind: "rotate"; quarterTurnsCounterClockwise: 1 | 2 | 3 }
  | { kind: "mirror"; axis: 0 | 1 }
  /** A clean aperture: the size kept, and its centre's distance from the centre of the picture. */
  | { kind: "crop"; width: number; height: number; centreOffsetX: number; centreOffsetY: number };

/** How the file says its colours are meant: a profile, or the numbers of an `nclx` box. */
export interface Colour {
  profile?: Buffer;
  nclx?: { primaries: number; transfer: number; matrix: number; fullRange: boolean };
}

export interface HeifLayout {
  primaryId: number;
  /** The item type of the primary item: `grid`, `hvc1`, `av01`, `iovl`... */
  primaryType: string;
  /** The items a grid is made of, in the order of the grid (row by row). */
  tileIds: number[];
  /** The size the file states for an item (`ispe`). */
  sizes: Map<number, { width: number; height: number }>;
  transforms: Transform[];
  colour: Colour;
}

interface Box {
  type: string;
  start: number;
  end: number;
}

const maxMetaBytes = 16 * 1024 * 1024;
const maxTopLevelBoxes = 64;
const maxProfileBytes = 512 * 1024;
/** The most boxes in one box (and so the most items, properties and associations): real files have hundreds. */
const maxBoxes = 16_384;
/** The most tiles a grid may have (the grid is decoded all at once). */
export const maxTiles = 512;
/** The most items in a file: ffprobe and ffmpeg set up one stream for each, so this bounds their memory. */
const maxItems = maxTiles + 128;

/**
 * What the `meta` box of a HEIC or AVIF file says about its primary item: its type, the tiles of a grid, the
 * sizes, the rotations, mirrors and crop it carries (`irot`, `imir`, `clap`) and its colours (`colr`). ffmpeg
 * does not report the orientation or the profile of a tile grid, so the file is asked here. Throws when the
 * layout can't be read: a picture shown wrongly is worse than no picture.
 */
export async function readHeifLayout(path: string): Promise<HeifLayout> {
  const meta = await readMetaBox(path);
  const boxes = [...childBoxes(meta, 4, meta.length)];
  const primary = boxes.find((box) => box.type === "pitm");
  const properties = boxes.find((box) => box.type === "iprp");
  if (!primary || !properties) throw new Error("The file has no primary item");
  const version = meta.readUInt8(primary.start);
  const primaryId =
    version === 0 ? meta.readUInt16BE(primary.start + 4) : meta.readUInt32BE(primary.start + 4);

  const types = readItemTypes(
    meta,
    boxes.find((box) => box.type === "iinf"),
  );
  const inner = [...childBoxes(meta, properties.start, properties.end)];
  const container = inner.find((box) => box.type === "ipco");
  const associations = inner.find((box) => box.type === "ipma");
  const candidates = container ? [...childBoxes(meta, container.start, container.end)] : [];
  const associated = associations
    ? readAssociations(meta, associations)
    : new Map<number, number[]>();

  const sizes = new Map<number, { width: number; height: number }>();
  for (const [itemId, indexes] of associated) {
    for (const index of indexes) {
      const property = candidates[index - 1];
      if (property?.type === "ispe") {
        sizes.set(itemId, {
          width: meta.readUInt32BE(property.start + 4),
          height: meta.readUInt32BE(property.start + 8),
        });
      }
    }
  }

  const transforms: Transform[] = [];
  let colour: Colour = {};
  const seen = new Set<string>();
  for (const index of associated.get(primaryId) ?? []) {
    const property = candidates[index - 1];
    // At most one crop, one rotation and one mirror
    if (property?.type === "clap" || property?.type === "irot" || property?.type === "imir") {
      if (seen.has(property.type))
        throw new Error("The picture has more than one " + property.type);
      seen.add(property.type);
    }
    if (property?.type === "clap") transforms.push(readAperture(meta, property.start));
    if (property?.type === "irot") {
      const turns = meta.readUInt8(property.start) & 3;
      if (turns === 1 || turns === 2 || turns === 3) {
        transforms.push({ kind: "rotate", quarterTurnsCounterClockwise: turns });
      }
    }
    if (property?.type === "imir") {
      transforms.push({ kind: "mirror", axis: (meta.readUInt8(property.start) & 1) === 0 ? 0 : 1 });
    }
    if (property?.type === "colr") colour = { ...colour, ...readColour(meta, property) };
  }
  return {
    primaryId,
    primaryType: types.get(primaryId) ?? "",
    tileIds: readReferences(
      meta,
      boxes.find((box) => box.type === "iref"),
      primaryId,
    ),
    sizes,
    transforms,
    colour,
  };
}

function readColour(meta: Buffer, box: Box): Colour {
  const kind = meta.toString("latin1", box.start, box.start + 4);
  if (kind === "nclx" && box.end - box.start >= 11) {
    return {
      nclx: {
        primaries: meta.readUInt16BE(box.start + 4),
        transfer: meta.readUInt16BE(box.start + 6),
        matrix: meta.readUInt16BE(box.start + 8),
        fullRange: (meta.readUInt8(box.start + 10) & 0x80) !== 0,
      },
    };
  }
  const size = box.end - box.start - 4;
  if ((kind === "prof" || kind === "rICC") && size > 0 && size <= maxProfileBytes) {
    return { profile: Buffer.from(meta.subarray(box.start + 4, box.end)) };
  }
  return {};
}

function readAperture(meta: Buffer, start: number): Transform {
  const fraction = (offset: number, signed: boolean) => {
    const numerator = signed ? meta.readInt32BE(start + offset) : meta.readUInt32BE(start + offset);
    const denominator = meta.readUInt32BE(start + offset + 4);
    if (denominator === 0) throw new Error("The crop is not valid");
    return numerator / denominator;
  };
  return {
    kind: "crop",
    width: fraction(0, false),
    height: fraction(8, false),
    centreOffsetX: fraction(16, true),
    centreOffsetY: fraction(24, true),
  };
}

/** The item type of each item, from the `infe` boxes of `iinf`. */
function readItemTypes(meta: Buffer, box: Box | undefined): Map<number, string> {
  const types = new Map<number, string>();
  if (!box) return types;
  const declared =
    meta.readUInt8(box.start) === 0
      ? meta.readUInt16BE(box.start + 4)
      : meta.readUInt32BE(box.start + 4);
  if (declared > maxItems) throw new Error("The file has too many items");
  const entries = meta.readUInt8(box.start) === 0 ? 2 : 4;
  for (const entry of childBoxes(meta, box.start + 4 + entries, box.end)) {
    const version = meta.readUInt8(entry.start);
    if (entry.type !== "infe" || version < 2) continue;
    if (types.size >= maxItems) throw new Error("The file has too many items");
    const wide = version >= 3;
    const at = entry.start + 4;
    types.set(
      wide ? meta.readUInt32BE(at) : meta.readUInt16BE(at),
      meta.toString("latin1", at + (wide ? 6 : 4), at + (wide ? 10 : 8)),
    );
  }
  return types;
}

/** The items the one `dimg` reference of the item lists, in order. */
function readReferences(meta: Buffer, box: Box | undefined, itemId: number): number[] {
  if (!box) return [];
  const wide = meta.readUInt8(box.start) !== 0;
  const size = wide ? 4 : 2;
  const read = (at: number) => (wide ? meta.readUInt32BE(at) : meta.readUInt16BE(at));
  let found: number[] | undefined;
  for (const reference of childBoxes(meta, box.start + 4, box.end)) {
    if (reference.type !== "dimg" || read(reference.start) !== itemId) continue;
    if (found) throw new Error("The item has more than one list of tiles");
    const count = meta.readUInt16BE(reference.start + size);
    const first = reference.start + size + 2;
    // The list must fit in its own box, and a grid has at most `maxTiles` tiles
    if (count > maxTiles || first + count * size > reference.end) {
      throw new Error("The list of tiles is not valid");
    }
    found = [];
    for (let index = 0; index < count; index += 1) found.push(read(first + index * size));
  }
  return found ?? [];
}

/** The 1-based property indexes `ipma` lists for each item, in order. */
function readAssociations(meta: Buffer, box: Box): Map<number, number[]> {
  const version = meta.readUInt8(box.start);
  const wideIndexes = (meta.readUIntBE(box.start + 1, 3) & 1) === 1;
  const entries = meta.readUInt32BE(box.start + 4);
  // Each entry takes at least 3 bytes
  if (entries > maxBoxes || 8 + entries * 3 > box.end - box.start) {
    throw new Error("The list of properties is not valid");
  }
  const found = new Map<number, number[]>();
  let position = box.start + 8;
  for (let entry = 0; entry < entries; entry += 1) {
    const id = version < 1 ? meta.readUInt16BE(position) : meta.readUInt32BE(position);
    position += version < 1 ? 2 : 4;
    const count = meta.readUInt8(position);
    position += 1;
    const indexes: number[] = [];
    for (let association = 0; association < count; association += 1) {
      indexes.push(
        wideIndexes ? meta.readUInt16BE(position) & 0x7fff : meta.readUInt8(position) & 0x7f,
      );
      position += wideIndexes ? 2 : 1;
    }
    if (position > box.end) throw new Error("The list of properties is not valid");
    found.set(id, indexes);
  }
  return found;
}

/** The contents of the `meta` box (after its header), found by walking the top-level boxes. */
async function readMetaBox(path: string): Promise<Buffer> {
  const file = await open(path, "r");
  try {
    const { size } = await file.stat();
    let offset = 0;
    for (let count = 0; count < maxTopLevelBoxes && offset + 8 <= size; count += 1) {
      const header = Buffer.alloc(16);
      await file.read(header, 0, 16, offset);
      const boxSize = header.readUInt32BE(0);
      const wide = boxSize === 1;
      const total = wide
        ? Number(header.readBigUInt64BE(8))
        : boxSize === 0
          ? size - offset
          : boxSize;
      const headerSize = wide ? 16 : 8;
      if (total < headerSize || offset + total > size) {
        throw new Error("The file's boxes are damaged");
      }
      if (header.toString("latin1", 4, 8) === "meta") {
        if (total > maxMetaBytes) throw new Error("The meta box is too large");
        const meta = Buffer.alloc(total - headerSize);
        await file.read(meta, 0, meta.length, offset + headerSize);
        return meta;
      }
      offset += total;
    }
    throw new Error("The file has no meta box");
  } finally {
    await file.close();
  }
}

function* childBoxes(buffer: Buffer, from: number, to: number): Generator<Box> {
  let position = from;
  let count = 0;
  while (position + 8 <= to) {
    count += 1;
    if (count > maxBoxes) throw new Error("The file has too many boxes");
    const size = buffer.readUInt32BE(position);
    if (size < 8 || position + size > to) throw new Error("The file's boxes are damaged");
    yield {
      type: buffer.toString("latin1", position + 4, position + 8),
      start: position + 8,
      end: position + size,
    };
    position += size;
  }
}
