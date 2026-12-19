import { readFileSync } from "node:fs";

/** Builds small HEIF files from the pieces of a real one, to test how the server reads their layout. */

export const u16 = (value: number) => {
  const bytes = Buffer.alloc(2);
  bytes.writeUInt16BE(value);
  return bytes;
};
export const u32 = (value: number) => {
  const bytes = Buffer.alloc(4);
  bytes.writeUInt32BE(value >>> 0);
  return bytes;
};
export const box = (type: string, ...parts: Buffer[]) => {
  const body = Buffer.concat(parts);
  return Buffer.concat([u32(body.length + 8), Buffer.from(type, "latin1"), body]);
};
const fullBox = (type: string, version: number, flags: number, ...parts: Buffer[]) =>
  box(type, u32((version << 24) | flags), ...parts);

export const ispe = (width: number, height: number) =>
  fullBox("ispe", 0, 0, u32(width), u32(height));
export const irot = (turns: number) => box("irot", Buffer.from([turns]));
export const imir = (axis: number) => box("imir", Buffer.from([axis]));
export const clap = (width: number, height: number, offsetX: number, offsetY: number) =>
  box(
    "clap",
    ...[width, 1, height, 1].map(u32),
    ...[Math.round(offsetX * 2), 2, Math.round(offsetY * 2), 2].map(u32),
  );
export const gridData = (rows: number, columns: number, width: number, height: number) =>
  Buffer.concat([Buffer.from([0, 0, rows - 1, columns - 1]), u16(width), u16(height)]);
export const overlayData = (width: number, height: number, offsets: [number, number][]) =>
  Buffer.concat([
    Buffer.from([0, 0]),
    ...[0, 0, 0, 65535, width, height].map(u16),
    ...offsets.flatMap(([x, y]) => [u16(x), u16(y)]),
  ]);

export interface Item {
  id: number;
  type: string;
  data: Buffer;
  props: Buffer[];
  hidden?: boolean;
  /** Item references by type, such as `{ dimg: [1, 2, 3, 4] }` for the tiles of a grid. */
  refs?: Record<string, number[]>;
}

/** The decoder settings, colour box and picture data of a single-picture HEIC file. */
export function tileOf(path: string) {
  const file = readFileSync(path);
  const find = (type: string) => {
    const at = file.indexOf(type, 0, "latin1") - 4;
    return file.subarray(at, at + file.readUInt32BE(at));
  };
  // The media data box comes last; its size is 1 when the real size follows the name
  const dataBox = file.indexOf("mdat", 0, "latin1") - 4;
  const headerSize = file.readUInt32BE(dataBox) === 1 ? 16 : 8;
  return { hvcC: find("hvcC"), colr: find("colr"), data: file.subarray(dataBox + headerSize) };
}

export function buildHeif(options: {
  items: Item[];
  primary: number;
  tail?: Buffer;
  /** Property indexes of 16 bits in `ipma`, as files with many properties have. */
  wideIndexes?: boolean;
  /** Bytes of padding inside the `meta` box. */
  padding?: number;
}): Buffer {
  const { items, primary, tail = Buffer.alloc(0), wideIndexes = false, padding = 0 } = options;
  const properties: Buffer[] = [];
  const associations = items.map((item) => {
    const indexes = item.props.map((property) => {
      let index = properties.findIndex((known) => known.equals(property));
      if (index < 0) index = properties.push(property) - 1;
      return index + 1;
    });
    const written = wideIndexes ? indexes.map((index) => u16(index)) : [Buffer.from(indexes)];
    return Buffer.concat([u16(item.id), Buffer.from([indexes.length]), ...written]);
  });
  const fileType = box("ftyp", Buffer.from("heic"), u32(0), Buffer.from("mif1heic"));
  const metaBox = (dataStart: number) => {
    let offset = dataStart;
    const locations = items.map((item) => {
      const location = Buffer.concat([
        u16(item.id),
        u16(0),
        u16(1),
        u32(offset),
        u32(item.data.length),
      ]);
      offset += item.data.length;
      return location;
    });
    const references = items.flatMap((item) =>
      Object.entries(item.refs ?? {}).map(([type, ids]) =>
        box(type, u16(item.id), u16(ids.length), ...ids.map(u16)),
      ),
    );
    return fullBox(
      "meta",
      0,
      0,
      fullBox("hdlr", 0, 0, u32(0), Buffer.from("pict"), Buffer.alloc(13)),
      fullBox("pitm", 0, 0, u16(primary)),
      fullBox("iloc", 0, 0, Buffer.from([0x44, 0]), u16(items.length), ...locations),
      fullBox(
        "iinf",
        0,
        0,
        u16(items.length),
        ...items.map((item) =>
          fullBox(
            "infe",
            2,
            item.hidden ? 1 : 0,
            u16(item.id),
            u16(0),
            Buffer.from(item.type),
            Buffer.from([0]),
          ),
        ),
      ),
      ...(padding > 0 ? [box("free", Buffer.alloc(padding))] : []),
      ...(references.length > 0 ? [fullBox("iref", 0, 0, ...references)] : []),
      box(
        "iprp",
        box("ipco", ...properties),
        fullBox("ipma", 0, wideIndexes ? 1 : 0, u32(items.length), ...associations),
      ),
    );
  };
  const metaLength = metaBox(0).length;
  return Buffer.concat([
    fileType,
    metaBox(fileType.length + metaLength + 8),
    box("mdat", ...items.map((item) => item.data)),
    tail,
  ]);
}
