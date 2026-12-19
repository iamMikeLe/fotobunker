import { open } from "node:fs/promises";

/** One step of the picture's orientation, applied in the order the file lists them. */
export type Transform =
  | { kind: "rotate"; quarterTurnsCounterClockwise: 1 | 2 | 3 }
  | { kind: "mirror"; axis: 0 | 1 }
  /** A clean aperture: the size kept, and its centre's distance from the centre of the picture. */
  | { kind: "crop"; width: number; height: number; centreOffsetX: number; centreOffsetY: number };

export interface PrimaryItem {
  itemId: number;
  transforms: Transform[];
}

interface Box {
  type: string;
  start: number;
  end: number;
}

const maxMetaBytes = 16 * 1024 * 1024;
const maxTopLevelBoxes = 64;

/**
 * The primary item of a HEIC or AVIF file and the rotations and mirrors it carries (`irot`, `imir`), read
 * from the `meta` box only. ffmpeg does not report the orientation of a tile grid, so the file says it here.
 * and the clean aperture (`clap`) some encoders use to trim odd sizes. Throws when the layout can't be read:
 * a picture shown wrongly is worse than no picture.
 */
export async function readPrimaryItem(path: string): Promise<PrimaryItem> {
  const meta = await readMetaBox(path);
  const boxes = [...childBoxes(meta, 4, meta.length)];
  const primary = boxes.find((box) => box.type === "pitm");
  const properties = boxes.find((box) => box.type === "iprp");
  if (!primary || !properties) throw new Error("The file has no primary item");
  const version = meta.readUInt8(primary.start);
  const itemId =
    version === 0 ? meta.readUInt16BE(primary.start + 4) : meta.readUInt32BE(primary.start + 4);

  const inner = [...childBoxes(meta, properties.start, properties.end)];
  const container = inner.find((box) => box.type === "ipco");
  const associations = inner.find((box) => box.type === "ipma");
  const found: Transform[] = [];
  if (!container || !associations) return { itemId, transforms: found };
  const candidates = [...childBoxes(meta, container.start, container.end)];
  for (const index of associatedProperties(meta, associations, itemId)) {
    const property = candidates[index - 1];
    if (property?.type === "clap") found.push(readAperture(meta, property.start));
    if (property?.type === "irot") {
      const turns = meta.readUInt8(property.start) & 3;
      if (turns > 0)
        found.push({ kind: "rotate", quarterTurnsCounterClockwise: turns as 1 | 2 | 3 });
    }
    if (property?.type === "imir") {
      found.push({ kind: "mirror", axis: (meta.readUInt8(property.start) & 1) as 0 | 1 });
    }
  }
  return { itemId, transforms: found };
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

/** The 1-based property indexes `ipma` lists for one item, in order. */
function associatedProperties(meta: Buffer, box: Box, itemId: number): number[] {
  const version = meta.readUInt8(box.start);
  const wideIndexes = (meta.readUIntBE(box.start + 1, 3) & 1) === 1;
  const entries = meta.readUInt32BE(box.start + 4);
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
    if (id === itemId) return indexes;
  }
  return [];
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
      if (total < headerSize || offset + total > size)
        throw new Error("The file's boxes are damaged");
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
  while (position + 8 <= to) {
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
